// SPDX-License-Identifier: GPL-2.0
/*
 * NOH-AN01 (Kirin 9000 / Linux 4.14.116) KernelSU-compatible LKM.
 * Compiled against NOH kernel source headers (Code_Opensource/kernel)
 * with the NOH device config; based on CDY-TN00 ksu_cdy.c (uapi 6).
 *
 * Provides:
 *   - prctl(0xdeadbeef, 2, ...) / reboot(0xdeadbeef,0xcafebabe,...) hook via
 *     sys_enter tracepoint + task_work, creating anon_inode:[ksu_driver] fds
 *     for the unmodified KernelSU v3.1.0 (uapi 6) manager and ksud.
 *   - Legacy uapi 6 ioctls used by libkernelsu.so / libksud.so of APK 32302.
 *   - sucompat path redirection (execve/faccessat/newfstatat -> /data/adb/su).
 *   - Credential-based root grant using prepare_creds()/commit_creds() with
 *     the SELinux shell type (permissive via GhostLock's permissive_map) and
 *     full capability sets. No global SELinux policy writes are performed.
 *
 * Module is loaded through the GhostLock arbitrary-write + builtin_trusted_keys
 * swap flow; it is signed with the locally trusted key.
 */
#define pr_fmt(fmt) "kernelsu_noh: " fmt

#include <linux/module.h>
#include <linux/kernel.h>
#include <linux/cred.h>
#include <linux/capability.h>
#include <linux/sched.h>
#include <linux/sched/signal.h>
#include <linux/sched/task.h>
#include <linux/mm.h>
#include <linux/mm_types.h>
#include <linux/fs.h>
#include <linux/fcntl.h>
#include <linux/file.h>
#include <linux/fdtable.h>
#include <linux/anon_inodes.h>
#include <linux/mutex.h>
#include <linux/spinlock.h>
#include <linux/slab.h>
#include <linux/uaccess.h>
#include <linux/uidgid.h>
#include <linux/tracepoint.h>
#include <linux/kallsyms.h>
#include <linux/string.h>
#include <linux/errno.h>
#include <linux/types.h>
#include <linux/atomic.h>
#include <linux/thread_info.h>
#include <linux/seccomp.h>
#include <linux/compat.h>
#include <linux/ioctl.h>
#include <linux/rcupdate.h>
#include <linux/workqueue.h>
#include <linux/key.h>
#include <asm/ptrace.h>
#include <asm/thread_info.h>
#include <asm/pgtable.h>
#include <asm/cmpxchg.h>

#define KSU_KERNEL_VER_CODE	32302U
#define KSU_UAPI_VERSION	6U

#define KSU_GET_INFO_FLAG_LKM		(1U << 0)
#define KSU_GET_INFO_FLAG_MANAGER	(1U << 1)
#define KSU_GET_INFO_FLAG_LATE_LOAD	(1U << 2)

#define KSU_PRCTL_OPTION	0xDEADBEEFU
#define KSU_INSTALL_MAGIC1	0xDEADBEEFU
#define KSU_INSTALL_MAGIC2	0xCAFEBABEU
#define KSU_PRCTL_GRANT_CTX_MAGIC	0x43545831ULL

#define KSU_ARM64_NR_FACCESSAT		48L
#define KSU_ARM64_NR_OPENAT		56L
#define KSU_ARM64_NR_NEWFSTATAT		79L
#define KSU_ARM64_NR_REBOOT		142L
#define KSU_ARM64_NR_PRCTL		167L
#define KSU_ARM64_NR_EXECVE		221L
#define KSU_ARM64_NR_EXECVEAT		281L
#define KSU_ARM64_NR_OPENAT2		437L
#define KSU_ARM64_NR_FACCESSAT2		439L
#define KSU_AT_EMPTY_PATH		0x1000U

#define KSU_SHELL_SID			1144U
#define KSU_SU_SID			1151U
/* SIDs in the kernel sidtab are assigned dynamically per boot; do not trust
 * the historical numeric values above.  Resolve from context strings at
 * module init via security_context_to_sid (kallsyms). */
typedef int (*ksu_ctx_to_sid_fn_t)(const char *scontext, u32 scontext_len,
				   u32 *sid, gfp_t gfp);
static u32 ksu_shell_sid = KSU_SHELL_SID;
static u32 ksu_su_sid = KSU_SU_SID;

#define KSU_MAX_ALLOW_UIDS		128U
#define KSU_MAX_PROFILES		64U
#define KSU_MAX_PACKAGE_NAME		256U
#define KSU_MAX_GROUPS			32U
#define KSU_SELINUX_DOMAIN		64U
#define KSU_APP_PROFILE_VER		2U

#define KSU_DRIVER_ANON_NAME		"[ksu_driver]"
#define KSU_SU_TARGET_PATH		"/data/adb/su"
#define KSU_MANAGER_PKG_NAME		"me.weishu.kernelsu"
/* Allowlist/profile persistence file (same path as upstream KernelSU).
 * Layout: u32 magic (0x7f4b5355), u32 version (3), then a sequence of
 * struct ksu_app_profile entries.  Without this, the superuser list lives
 * only in module RAM and resets every time the LKM is reloaded (reboot). */
#define KSU_ALLOWLIST_PATH		"/data/adb/ksu/.allowlist"
#define KSU_ALLOWLIST_FILE_MAGIC	0x7f4b5355U
#define KSU_ALLOWLIST_FILE_VERSION	3U

/* Legacy uapi 6 ioctls exactly as used by APK 3.1.0 (32302). */
#define KSU_IOCTL_GRANT_ROOT		_IOC(_IOC_NONE, 'K', 0x01, 0)
#define KSU_IOCTL_GET_INFO_LEGACY	_IOC(_IOC_READ, 'K', 0x02, 0)
#define KSU_IOCTL_REPORT_EVENT		_IOC(_IOC_WRITE, 'K', 0x03, 0)
#define KSU_IOCTL_SET_SEPOLICY		_IOC(_IOC_READ | _IOC_WRITE, 'K', 0x04, 0)
#define KSU_IOCTL_CHECK_SAFEMODE	_IOC(_IOC_READ, 'K', 0x05, 0)
#define KSU_IOCTL_GET_ALLOW_LIST_LEGACY	_IOC(_IOC_READ | _IOC_WRITE, 'K', 0x06, 0)
#define KSU_IOCTL_GET_DENY_LIST_LEGACY	_IOC(_IOC_READ | _IOC_WRITE, 'K', 0x07, 0)
#define KSU_IOCTL_UID_GRANTED_ROOT	_IOC(_IOC_READ | _IOC_WRITE, 'K', 0x08, 0)
#define KSU_IOCTL_UID_SHOULD_UMOUNT	_IOC(_IOC_READ | _IOC_WRITE, 'K', 0x09, 0)
#define KSU_IOCTL_GET_MANAGER_APPID	_IOC(_IOC_READ | _IOC_WRITE, 'K', 0x0a, 0)
#define KSU_IOCTL_GET_APP_PROFILE	_IOC(_IOC_READ | _IOC_WRITE, 'K', 0x0b, 0)
#define KSU_IOCTL_SET_APP_PROFILE	_IOC(_IOC_WRITE, 'K', 0x0c, 0)
#define KSU_IOCTL_GET_FEATURE		_IOC(_IOC_READ | _IOC_WRITE, 'K', 0x0d, 0)
#define KSU_IOCTL_SET_FEATURE		_IOC(_IOC_WRITE, 'K', 0x0e, 0)
#define KSU_IOCTL_GET_WRAPPER_FD	_IOC(_IOC_WRITE, 'K', 0x0f, 0)
#define KSU_IOCTL_MANAGE_MARK		_IOC(_IOC_READ | _IOC_WRITE, 'K', 0x10, 0)
#define KSU_IOCTL_NUKE_EXT4_SYSFS	_IOC(_IOC_WRITE, 'K', 0x11, 0)
#define KSU_IOCTL_ADD_TRY_UMOUNT	_IOC(_IOC_WRITE, 'K', 0x12, 0)
#define KSU_IOCTL_SET_INIT_PGRP		_IOC(_IOC_NONE, 'K', 0x13, 0)
#define KSU_IOCTL_GET_SULOG_FD		_IOW('K', 0x14, struct ksu_get_sulog_fd_cmd)
#define KSU_IOCTL_LATE_LOAD_COMPLETE	_IOC(_IOC_NONE, 'K', 0x15, 0)
#define KSU_IOCTL_COMPAT_BATCH_V16	_IOW('K', 0x16, struct ksu_batch_cmd_v16)
#define KSU_IOCTL_CHECK_FASTBOOTD_RESCUE _IOC(_IOC_READ, 'K', 0x17, 0)

#define KSU_FEATURE_SU_COMPAT		0U
#define KSU_FEATURE_KERNEL_UMOUNT	1U
#define KSU_FEATURE_SULOG		3U
#define KSU_FEATURE_SELINUX_HIDE	4U

#define KSU_PRCTL_CMD_GRANT_ROOT	0U
#define KSU_PRCTL_CMD_GET_VERSION	2U
#define KSU_PRCTL_CMD_GET_ALLOW_LIST	5U
#define KSU_PRCTL_CMD_GET_DENY_LIST	6U
#define KSU_PRCTL_CMD_REPORT_EVENT	7U
#define KSU_PRCTL_CMD_SET_SEPOLICY	8U
#define KSU_PRCTL_CMD_CHECK_SAFEMODE	9U
#define KSU_PRCTL_CMD_GET_APP_PROFILE	10U
#define KSU_PRCTL_CMD_SET_APP_PROFILE	11U
#define KSU_PRCTL_CMD_UID_GRANTED_ROOT	12U
#define KSU_PRCTL_CMD_UID_SHOULD_UMOUNT	13U
#define KSU_PRCTL_CMD_IS_SU_ENABLED	14U
#define KSU_PRCTL_CMD_ENABLE_SU		15U
#define KSU_PRCTL_CMD_GET_MANAGER_UID	16U
#define KSU_PRCTL_CMD_GET_FD		100U

struct ksu_get_info_cmd {
	u32 version;
	u32 flags;
	u32 features;
	u32 uapi_version;
};

struct ksu_get_feature_cmd {
	u32 id;
	u32 _pad0;
	u64 value;
	u8 supported;
	u8 _pad1[7];
};

struct ksu_set_feature_cmd {
	u32 id;
	u32 _pad0;
	u64 value;
};

struct ksu_uid_granted_root_cmd {
	u32 uid;
	u8 granted;
	u8 _pad[3];
};

struct ksu_uid_should_umount_cmd {
	u32 uid;
	u8 should_umount;
	u8 _pad[3];
};

struct ksu_get_manager_appid_cmd {
	u32 appid;
};

struct ksu_root_profile {
	s32 uid;
	s32 gid;
	s32 groups_count;
	s32 groups[KSU_MAX_GROUPS];
	u32 _pad_cap;
	u64 capabilities;
	u64 _pad_cap2[2];
	char selinux_domain[KSU_SELINUX_DOMAIN];
	s32 namespaces;
	u32 _pad_ns;
};

struct ksu_app_profile {
	u32 version;
	char key[KSU_MAX_PACKAGE_NAME];
	s32 current_uid;
	u8 allow_su;
	u8 _pad0[7];
	union {
		struct {
			u8 use_default;
			char template_name[KSU_MAX_PACKAGE_NAME];
			u8 _pad1[7];
			struct ksu_root_profile profile;
		} rp;
		struct {
			u8 use_default;
			u8 umount_modules;
			u8 _pad2[0x1f6];
		} nrp;
	};
};

struct ksu_manage_mark_cmd {
	u32 operation;
	s32 pid;
	u32 result;
};

struct ksu_get_wrapper_fd_cmd {
	s32 fd;
	u32 flags;
};

struct ksu_report_event_cmd {
	u32 event;
};

struct ksu_set_sepolicy_cmd {
	u64 data_len;
	u64 data_ptr;
};

struct ksu_check_safemode_cmd {
	u8 in_safe_mode;
};

struct ksu_check_fastbootd_cmd {
	u8 in_fastbootd_rescue;
};

struct ksu_add_try_umount_cmd {
	u64 arg;
	u32 flags;
	u8 mode;
	u8 _pad[3];
};

struct ksu_get_sulog_fd_cmd {
	u32 flags;
};

struct ksu_batch_cmd_v16 {
	u64 arg0;
	u64 arg1;
	u32 count;
	u32 flags;
};

struct ksu_tsec {
	u32 osid;
	u32 sid;
	u32 exec_sid;
	u32 create_sid;
	u32 keycreate_sid;
	u32 sockcreate_sid;
};

enum ksu_dispatch_kind {
	KSU_DISPATCH_NONE = 0,
	KSU_DISPATCH_PRCTL,
	KSU_DISPATCH_REBOOT_FD,
};

struct ksu_syscall_args {
	enum ksu_dispatch_kind kind;
	u32 cmd;
	u64 arg2;
	u64 arg3;
	u64 arg4;
};

struct ksu_tw_req {
	struct callback_head cb;
	struct ksu_syscall_args args;
};

static DEFINE_MUTEX(ksu_lock);
static DEFINE_SPINLOCK(ksu_fast_allow_lock);
static u32 ksu_allow_uids[KSU_MAX_ALLOW_UIDS] = { 2000U };
static u32 ksu_allow_count = 1U;
static u32 ksu_fast_allow_uids[KSU_MAX_ALLOW_UIDS] = { 2000U };
static u32 ksu_fast_allow_count = 1U;
static u32 ksu_manager_appid;
static atomic_t ksu_fast_manager_uid = ATOMIC_INIT(0);
static u64 ksu_feature_su_compat = 1ULL;
static u64 ksu_feature_kernel_umount;
static atomic_t ksu_fast_su_compat = ATOMIC_INIT(1);
static struct ksu_app_profile ksu_profiles[KSU_MAX_PROFILES];
static u32 ksu_profile_count;
static u32 ksu_event_flags;

static struct tracepoint *ksu_sys_enter_tp;
static struct callback_head *ksu_work_exited;
static bool ksu_tp_registered;

static void ksu_persist_work_fn(struct work_struct *work);
static DECLARE_WORK(ksu_persist_work, ksu_persist_work_fn);
/* Session keyring captured at module init (contains the f2fs/fscrypt keys of
 * this boot).  kworkers have no session keyring, so file access on the
 * encrypted /data f2fs would fail with -ENOKEY without borrowing this. */
static struct key *ksu_fs_session_keyring;

/* Grab PID 1's session keyring: it is the keyring inherited by adbd/zygote
 * and holds this boot's fscrypt keys.  stage5 switched its own session
 * keyring to noh_ksu_ring, so current_cred() at module init is NOT usable. */
static void ksu_capture_init_keyring(void)
{
	struct pid *pid;
	struct task_struct *task;
	const struct cred *cred;
	struct key *kr = NULL;

	pid = find_get_pid(1);
	if (!pid)
		return;
	rcu_read_lock();
	task = pid_task(pid, PIDTYPE_PID);
	if (task) {
		cred = __task_cred(task);
		if (cred)
			kr = rcu_dereference(cred->session_keyring);
		if (kr)
			ksu_fs_session_keyring = key_get(kr);
	}
	rcu_read_unlock();
	put_pid(pid);
	if (ksu_fs_session_keyring)
		pr_info("fs keyring from pid1: %px desc=%s serial=%d\n",
			ksu_fs_session_keyring,
			ksu_fs_session_keyring->description,
			ksu_fs_session_keyring->serial);
	else
		pr_info("fs keyring from pid1: none\n");
}

static const struct file_operations ksu_drv_fops;

static u32 ksu_current_uid(void)
{
	return (u32)from_kuid(&init_user_ns, current_uid());
}

static u32 ksu_current_euid(void)
{
	return (u32)from_kuid(&init_user_ns, current_euid());
}

static bool ksu_uid_allowed_locked(u32 uid)
{
	u32 i;

	if (uid == 0U)
		return true;
	for (i = 0U; i < ksu_allow_count; i++) {
		if (ksu_allow_uids[i] == uid)
			return true;
	}
	return false;
}

static void ksu_sync_fast_allow_locked(void)
{
	unsigned long flags;
	u32 cnt = ksu_allow_count;

	if (cnt > KSU_MAX_ALLOW_UIDS)
		cnt = KSU_MAX_ALLOW_UIDS;
	spin_lock_irqsave(&ksu_fast_allow_lock, flags);
	ksu_fast_allow_count = cnt;
	if (cnt)
		memcpy(ksu_fast_allow_uids, ksu_allow_uids, cnt * sizeof(u32));
	spin_unlock_irqrestore(&ksu_fast_allow_lock, flags);
}

static bool ksu_uid_allowed_atomic(u32 uid)
{
	unsigned long flags;
	bool found = false;
	u32 mgr, i;

	if (uid == 0U)
		return true;
	mgr = (u32)atomic_read(&ksu_fast_manager_uid);
	if (mgr != 0U && uid == mgr)
		return true;
	spin_lock_irqsave(&ksu_fast_allow_lock, flags);
	for (i = 0U; i < ksu_fast_allow_count; i++) {
		if (ksu_fast_allow_uids[i] == uid) {
			found = true;
			break;
		}
	}
	spin_unlock_irqrestore(&ksu_fast_allow_lock, flags);
	return found;
}

static int ksu_add_uid_locked(u32 uid)
{
	u32 i;

	if (uid == 0U)
		return 0;
	for (i = 0U; i < ksu_allow_count; i++) {
		if (ksu_allow_uids[i] == uid)
			return 0;
	}
	if (ksu_allow_count >= KSU_MAX_ALLOW_UIDS)
		return -ENOSPC;
	ksu_allow_uids[ksu_allow_count++] = uid;
	ksu_sync_fast_allow_locked();
	return 0;
}

static int ksu_del_uid_locked(u32 uid)
{
	u32 i;

	if (uid == 0U)
		return -EINVAL;
	for (i = 0U; i < ksu_allow_count; i++) {
		if (ksu_allow_uids[i] == uid) {
			ksu_allow_uids[i] = ksu_allow_uids[ksu_allow_count - 1U];
			ksu_allow_uids[ksu_allow_count - 1U] = 0U;
			ksu_allow_count--;
			ksu_sync_fast_allow_locked();
			return 0;
		}
	}
	return -ENOENT;
}

static bool ksu_is_privileged_uid(u32 uid)
{
	bool ok;
	u32 mgr;

	if (uid == 0U)
		return true;
	mutex_lock(&ksu_lock);
	mgr = ksu_manager_appid;
	mutex_unlock(&ksu_lock);
	if (mgr != 0U && uid == mgr)
		return true;
	mutex_lock(&ksu_lock);
	ok = ksu_uid_allowed_locked(uid);
	mutex_unlock(&ksu_lock);
	return ok;
}

static bool ksu_is_admin(void)
{
	u32 uid = ksu_current_uid();
	u32 euid = ksu_current_euid();
	u32 mgr;

	if (uid == 0U || euid == 0U)
		return true;
	mutex_lock(&ksu_lock);
	mgr = ksu_manager_appid;
	mutex_unlock(&ksu_lock);
	return mgr != 0U && uid == mgr;
}

static bool ksu_is_privileged(void)
{
	u32 uid = ksu_current_uid();
	u32 euid = ksu_current_euid();

	if (uid == 0U || euid == 0U)
		return true;
	return ksu_is_privileged_uid(uid);
}

static bool ksu_try_bind_manager_uid(u32 uid)
{
	bool bound = false;

	if (uid < 10000U)
		return false;
	mutex_lock(&ksu_lock);
	if (ksu_manager_appid == 0U) {
		ksu_manager_appid = uid;
		atomic_set(&ksu_fast_manager_uid, (int)uid);
		bound = true;
	} else if (ksu_manager_appid == uid) {
		bound = true;
	}
	mutex_unlock(&ksu_lock);
	return bound;
}

static bool ksu_is_manager_cmdline(void)
{
	struct mm_struct *mm = current->mm;
	unsigned long start, end, len;
	char buf[64];

	if (!mm)
		return false;
	start = READ_ONCE(mm->arg_start);
	end = READ_ONCE(mm->arg_end);
	if (!start || end <= start)
		return false;
	len = end - start;
	if (len >= sizeof(buf))
		len = sizeof(buf) - 1U;
	memset(buf, 0, sizeof(buf));
	if (copy_from_user(buf, (const void __user *)start, len))
		return false;
	buf[sizeof(buf) - 1U] = '\0';
	if (strcmp(buf, KSU_MANAGER_PKG_NAME) == 0)
		return true;
	if (strncmp(buf, KSU_MANAGER_PKG_NAME ":",
		    sizeof(KSU_MANAGER_PKG_NAME)) == 0)
		return true;
	return false;
}

static bool ksu_caller_authorized(u32 uid, u32 euid)
{
	if (ksu_is_manager_cmdline()) {
		if (uid == 0U || ksu_try_bind_manager_uid(uid))
			return true;
	}
	if (uid == 0U || euid == 0U || uid == 2000U)
		return true;
	return ksu_is_privileged_uid(uid);
}

static void ksu_disable_seccomp(void)
{
	unsigned long flags;
	struct sighand_struct *sighand;

	clear_bit(PFA_NO_NEW_PRIVS, &current->atomic_flags);
	if (!test_tsk_thread_flag(current, TIF_SECCOMP) &&
	    current->seccomp.mode == SECCOMP_MODE_DISABLED &&
	    current->seccomp.filter == NULL)
		return;

	sighand = current->sighand;
	if (sighand) {
		spin_lock_irqsave(&sighand->siglock, flags);
		clear_tsk_thread_flag(current, TIF_SECCOMP);
		smp_wmb();
		current->seccomp.mode = SECCOMP_MODE_DISABLED;
		current->seccomp.filter = NULL;
		spin_unlock_irqrestore(&sighand->siglock, flags);
	} else {
		clear_tsk_thread_flag(current, TIF_SECCOMP);
		smp_wmb();
		current->seccomp.mode = SECCOMP_MODE_DISABLED;
		current->seccomp.filter = NULL;
	}
}

static void ksu_set_cred_tsec(struct cred *new, u32 sid)
{
	struct ksu_tsec *tsec = (struct ksu_tsec *)new->security;

	if (!tsec)
		return;
	tsec->osid = sid;
	tsec->sid = sid;
	tsec->exec_sid = 0U;
	tsec->create_sid = 0U;
	tsec->keycreate_sid = 0U;
	tsec->sockcreate_sid = 0U;
}

static int ksu_grant_current_root(u32 sid)
{
	struct cred *new;
	int ret;

	new = prepare_creds();
	if (!new)
		return -ENOMEM;
	new->uid = GLOBAL_ROOT_UID;
	new->gid = GLOBAL_ROOT_GID;
	new->suid = GLOBAL_ROOT_UID;
	new->sgid = GLOBAL_ROOT_GID;
	new->euid = GLOBAL_ROOT_UID;
	new->egid = GLOBAL_ROOT_GID;
	new->fsuid = GLOBAL_ROOT_UID;
	new->fsgid = GLOBAL_ROOT_GID;
	new->securebits = 0U;
	new->cap_inheritable = CAP_FULL_SET;
	new->cap_permitted = CAP_FULL_SET;
	new->cap_effective = CAP_FULL_SET;
	new->cap_bset = CAP_FULL_SET;
	new->cap_ambient = CAP_FULL_SET;
	ksu_set_cred_tsec(new, sid);
	ret = commit_creds(new);
	if (ret == 0)
		ksu_disable_seccomp();
	return ret;
}

static int ksu_find_driver_fd_cb(const void *data, struct file *file,
				 unsigned int fd)
{
	(void)data;
	if (file && file->f_op == &ksu_drv_fops)
		return (int)(fd + 1U);
	return 0;
}

static int ksu_ensure_driver_fd(bool cloexec)
{
	int found;
	int flags = O_RDWR | (cloexec ? O_CLOEXEC : 0);

	if (!current->files)
		return -EBADF;
	found = iterate_fd(current->files, 0U, ksu_find_driver_fd_cb, NULL);
	if (found > 0)
		return found - 1;
	return anon_inode_getfd(KSU_DRIVER_ANON_NAME, &ksu_drv_fops, NULL,
				flags);
}

static void ksu_reply_ok(u64 ptr)
{
	u32 ok = KSU_PRCTL_OPTION;

	if (ptr)
		(void)copy_to_user((void __user *)(uintptr_t)ptr, &ok,
				   sizeof(ok));
}

static bool ksu_feature_su_enabled(void)
{
	bool v;

	mutex_lock(&ksu_lock);
	v = ksu_feature_su_compat != 0ULL;
	mutex_unlock(&ksu_lock);
	return v;
}

static bool ksu_feature_umount_enabled(void)
{
	bool v;

	mutex_lock(&ksu_lock);
	v = ksu_feature_kernel_umount != 0ULL;
	mutex_unlock(&ksu_lock);
	return v;
}

static void ksu_set_su_enabled(bool on)
{
	mutex_lock(&ksu_lock);
	ksu_feature_su_compat = on ? 1ULL : 0ULL;
	atomic_set(&ksu_fast_su_compat, on ? 1 : 0);
	mutex_unlock(&ksu_lock);
}

static struct ksu_app_profile *ksu_find_profile_locked(const char *key)
{
	u32 i;

	for (i = 0U; i < ksu_profile_count; i++) {
		if (strncmp(ksu_profiles[i].key, key,
			    KSU_MAX_PACKAGE_NAME) == 0)
			return &ksu_profiles[i];
	}
	return NULL;
}

static void ksu_fill_default_profile(struct ksu_app_profile *out,
				     const struct ksu_app_profile *req,
				     bool allowed)
{
	memset(out, 0, sizeof(*out));
	out->version = 2U;
	memcpy(out->key, req->key, sizeof(out->key));
	out->current_uid = req->current_uid;
	out->allow_su = allowed ? 1U : 0U;
	out->rp.use_default = 1U;
	out->rp.profile.uid = 0;
	out->rp.profile.gid = 0;
	out->rp.profile.groups_count = 0;
	out->rp.profile.capabilities = 0ULL;
	strlcpy(out->rp.profile.selinux_domain, "u:r:shell:s0",
		sizeof(out->rp.profile.selinux_domain));
	out->rp.profile.namespaces = 0;
}

static int ksu_get_app_profile_user(void __user *uarg)
{
	struct ksu_app_profile *req;
	struct ksu_app_profile *found;
	struct ksu_app_profile *out;
	int ret = 0;

	if (!ksu_is_privileged())
		return -EPERM;
	req = kmalloc(sizeof(*req), GFP_KERNEL);
	if (!req)
		return -ENOMEM;
	out = kmalloc(sizeof(*out), GFP_KERNEL);
	if (!out) {
		kfree(req);
		return -ENOMEM;
	}
	if (copy_from_user(req, uarg, sizeof(*req))) {
		kfree(out);
		kfree(req);
		return -EFAULT;
	}
	if (!memchr(req->key, '\0', sizeof(req->key))) {
		kfree(out);
		kfree(req);
		return -EINVAL;
	}
	mutex_lock(&ksu_lock);
	found = ksu_find_profile_locked(req->key);
	if (found) {
		memcpy(out, found, sizeof(*out));
		/* keep key/uid supplied by the manager in sync */
		out->current_uid = req->current_uid;
		out->allow_su = ksu_uid_allowed_locked((u32)req->current_uid) ? 1U : 0U;
	} else {
		ksu_fill_default_profile(out, req,
			ksu_uid_allowed_locked((u32)req->current_uid));
	}
	mutex_unlock(&ksu_lock);
	if (copy_to_user(uarg, out, sizeof(*out)))
		ret = -EFAULT;
	kfree(out);
	kfree(req);
	return ret;
}

/* Update one profile slot and the uid allowlist; caller holds ksu_lock. */
static int ksu_store_profile_locked(const struct ksu_app_profile *in)
{
	struct ksu_app_profile *slot;
	int ret = 0;

	if (in->version < KSU_APP_PROFILE_VER || in->version > 4U ||
	    !memchr(in->key, '\0', sizeof(in->key)))
		return -EINVAL;
	slot = ksu_find_profile_locked(in->key);
	if (!slot) {
		if (ksu_profile_count >= KSU_MAX_PROFILES)
			return -ENOSPC;
		slot = &ksu_profiles[ksu_profile_count++];
	}
	memcpy(slot, in, sizeof(*slot));
	if (in->current_uid > 0) {
		if (in->allow_su) {
			ret = ksu_add_uid_locked((u32)in->current_uid);
		} else {
			ret = ksu_del_uid_locked((u32)in->current_uid);
			/* already absent is not an error */
			if (ret == -ENOENT)
				ret = 0;
		}
	}
	return ret;
}

static int ksu_set_app_profile_user(void __user *uarg)
{
	struct ksu_app_profile *req;
	int ret = 0;

	if (!ksu_is_admin())
		return -EPERM;
	req = kmalloc(sizeof(*req), GFP_KERNEL);
	if (!req)
		return -ENOMEM;
	if (copy_from_user(req, uarg, sizeof(*req))) {
		kfree(req);
		return -EFAULT;
	}
	if (req->version < KSU_APP_PROFILE_VER || req->version > 4U ||
	    !memchr(req->key, '\0', sizeof(req->key))) {
		kfree(req);
		return -EINVAL;
	}
	mutex_lock(&ksu_lock);
	ret = ksu_store_profile_locked(req);
	mutex_unlock(&ksu_lock);
	kfree(req);
	/* Persist asynchronously (kworker context can sleep on file I/O). */
	if (ret == 0)
		schedule_work(&ksu_persist_work);
	return ret;
}

/* Temporarily assume root credentials with full caps while keeping (or
 * borrowing) the fscrypt-capable session keyring, so open/read/write on
 * /data/adb/ksu/.allowlist works from any context (kworker or app process). */
static const struct cred *ksu_enter_fs_root(void)
{
	struct cred *new;
	struct key *old_key;
	const struct cred *old;

	new = prepare_creds();
	if (!new)
		return NULL;
	new->uid = GLOBAL_ROOT_UID;
	new->gid = GLOBAL_ROOT_GID;
	new->suid = GLOBAL_ROOT_UID;
	new->sgid = GLOBAL_ROOT_GID;
	new->euid = GLOBAL_ROOT_UID;
	new->egid = GLOBAL_ROOT_GID;
	new->fsuid = GLOBAL_ROOT_UID;
	new->fsgid = GLOBAL_ROOT_GID;
	new->securebits = 0U;
	new->cap_inheritable = CAP_FULL_SET;
	new->cap_permitted = CAP_FULL_SET;
	new->cap_effective = CAP_FULL_SET;
	new->cap_bset = CAP_FULL_SET;
	new->cap_ambient = CAP_FULL_SET;
	if (ksu_fs_session_keyring) {
		old_key = new->session_keyring;
		rcu_assign_pointer(new->session_keyring,
				   key_get(ksu_fs_session_keyring));
		if (old_key)
			key_put(old_key);
	}
	old = override_creds(new);
	put_cred(new);
	return old;
}

static void ksu_leave_fs_root(const struct cred *old)
{
	if (old)
		revert_creds(old);
}

static void ksu_persist_work_fn(struct work_struct *work)
{
	struct file *fp;
	loff_t off = 0;
	u32 magic = KSU_ALLOWLIST_FILE_MAGIC;
	u32 version = KSU_ALLOWLIST_FILE_VERSION;
	u32 i, count;
	const struct cred *old_cred;

	(void)work;
	old_cred = ksu_enter_fs_root();
	mutex_lock(&ksu_lock);
	fp = filp_open(KSU_ALLOWLIST_PATH,
		       O_WRONLY | O_CREAT | O_TRUNC, 0644);
	if (IS_ERR(fp) && PTR_ERR(fp) == -ENOKEY) {
		/* On this Huawei f2fs, creating an entry from kworker context
		 * (no fscrypt/sdp session key) returns -ENOKEY after the 0-byte
		 * inode has been created.  Re-open the just-created file without
		 * O_CREAT; writing an existing inode works from kworker. */
		fp = filp_open(KSU_ALLOWLIST_PATH, O_WRONLY | O_TRUNC, 0);
	}
	if (IS_ERR(fp)) {
		mutex_unlock(&ksu_lock);
		ksu_leave_fs_root(old_cred);
		pr_err("allowlist save: open %s failed: %ld\n",
		       KSU_ALLOWLIST_PATH, PTR_ERR(fp));
		return;
	}
	if (kernel_write(fp, &magic, sizeof(magic), &off) !=
	    (ssize_t)sizeof(magic))
		goto short_write;
	if (kernel_write(fp, &version, sizeof(version), &off) !=
	    (ssize_t)sizeof(version))
		goto short_write;
	count = ksu_profile_count;
	if (count > KSU_MAX_PROFILES)
		count = KSU_MAX_PROFILES;
	for (i = 0U; i < count; i++) {
		if (kernel_write(fp, &ksu_profiles[i],
				 sizeof(ksu_profiles[i]), &off) !=
		    (ssize_t)sizeof(ksu_profiles[i]))
			goto short_write;
	}
	pr_info("allowlist saved: %u profiles, %u uids\n",
		count, ksu_allow_count);
	goto out_close;

short_write:
	pr_err("allowlist save: short write\n");
out_close:
	mutex_unlock(&ksu_lock);
	filp_close(fp, NULL);
	ksu_leave_fs_root(old_cred);
}

/* Restore persisted profiles/allowlist at module init (before hook install). */
static void ksu_load_allow_list(void)
{
	struct file *fp;
	loff_t off = 0;
	u32 magic = 0U, version = 0U;
	u32 loaded = 0U, skipped = 0U;
	ssize_t nr;
	const struct cred *old_cred;

	old_cred = ksu_enter_fs_root();
	fp = filp_open(KSU_ALLOWLIST_PATH, O_RDONLY, 0);
	if (IS_ERR(fp)) {
		ksu_leave_fs_root(old_cred);
		pr_info("allowlist load: %s not present (%ld)\n",
			KSU_ALLOWLIST_PATH, PTR_ERR(fp));
		return;
	}
	nr = kernel_read(fp, &magic, sizeof(magic), &off);
	if (nr != (ssize_t)sizeof(magic) ||
	    magic != KSU_ALLOWLIST_FILE_MAGIC) {
		pr_err("allowlist load: bad magic (nr=%zd magic=0x%x)\n",
		       nr, magic);
		goto out;
	}
	nr = kernel_read(fp, &version, sizeof(version), &off);
	if (nr != (ssize_t)sizeof(version) ||
	    version != KSU_ALLOWLIST_FILE_VERSION) {
		pr_err("allowlist load: bad version (nr=%zd ver=%u)\n",
		       nr, version);
		goto out;
	}
	for (;;) {
		struct ksu_app_profile *p = kmalloc(sizeof(*p), GFP_KERNEL);
		int ret;

		if (!p)
			break;
		nr = kernel_read(fp, p, sizeof(*p), &off);
		if (nr != (ssize_t)sizeof(*p)) {
			kfree(p);
			break;
		}
		mutex_lock(&ksu_lock);
		ret = ksu_store_profile_locked(p);
		mutex_unlock(&ksu_lock);
		if (ret == 0)
			loaded++;
		else
			skipped++;
		kfree(p);
	}
	pr_info("allowlist loaded: %u profiles (%u skipped), %u uids\n",
		loaded, skipped, ksu_allow_count);
out:
	filp_close(fp, NULL);
	ksu_leave_fs_root(old_cred);
}

static int ksu_handle_get_allow_list(void __user *uarg, bool allow_mode)
{
	u32 tmp[KSU_MAX_ALLOW_UIDS];
	u32 total = 0U, i, cnt;
	u32 count_out;

	if (!ksu_is_privileged())
		return -EPERM;

	mutex_lock(&ksu_lock);
	if (allow_mode) {
		total = ksu_allow_count;
		if (total > KSU_MAX_ALLOW_UIDS)
			total = KSU_MAX_ALLOW_UIDS;
		if (total)
			memcpy(tmp, ksu_allow_uids, total * sizeof(u32));
	} else {
		for (i = 0U; i < ksu_profile_count && total < KSU_MAX_ALLOW_UIDS;
		     i++) {
			if (!ksu_profiles[i].allow_su)
				tmp[total++] = (u32)ksu_profiles[i].current_uid;
		}
	}
	mutex_unlock(&ksu_lock);

	cnt = total;
	count_out = cnt;
	if (cnt && copy_to_user(uarg, tmp, cnt * sizeof(u32)))
		return -EFAULT;
	if (copy_to_user((u8 __user *)uarg + 0x200U, &count_out,
			 sizeof(count_out)))
		return -EFAULT;
	return 0;
}

static int ksu_handle_get_feature_user(void __user *uarg)
{
	struct ksu_get_feature_cmd cmd;
	u64 val = 0ULL;
	u8 supported = 0U;

	if (copy_from_user(&cmd, uarg, sizeof(cmd)))
		return -EFAULT;
	mutex_lock(&ksu_lock);
	switch (cmd.id) {
	case KSU_FEATURE_SU_COMPAT:
		val = ksu_feature_su_compat;
		supported = 1U;
		break;
	case KSU_FEATURE_KERNEL_UMOUNT:
		val = ksu_feature_kernel_umount;
		supported = 1U;
		break;
	case KSU_FEATURE_SULOG:
	case KSU_FEATURE_SELINUX_HIDE:
	default:
		val = 0ULL;
		supported = 0U;
		break;
	}
	mutex_unlock(&ksu_lock);
	cmd.value = val;
	cmd.supported = supported;
	if (copy_to_user(uarg, &cmd, sizeof(cmd)))
		return -EFAULT;
	return 0;
}

static int ksu_handle_set_feature_user(void __user *uarg)
{
	struct ksu_set_feature_cmd cmd;
	int ret = 0;

	if (!ksu_is_admin())
		return -EPERM;
	if (copy_from_user(&cmd, uarg, sizeof(cmd)))
		return -EFAULT;
	mutex_lock(&ksu_lock);
	switch (cmd.id) {
	case KSU_FEATURE_SU_COMPAT:
		ksu_feature_su_compat = cmd.value ? 1ULL : 0ULL;
		atomic_set(&ksu_fast_su_compat, cmd.value ? 1 : 0);
		break;
	case KSU_FEATURE_KERNEL_UMOUNT:
		ksu_feature_kernel_umount = cmd.value ? 1ULL : 0ULL;
		break;
	default:
		ret = -EOPNOTSUPP;
		break;
	}
	mutex_unlock(&ksu_lock);
	return ret;
}

static long ksu_drv_ioctl(struct file *file, unsigned int cmd,
			  unsigned long arg)
{
	void __user *uarg = (void __user *)arg;
	u32 uid = ksu_current_uid();
	u32 euid = ksu_current_euid();

	(void)file;
	switch (cmd) {
	case KSU_IOCTL_GRANT_ROOT:
		if (!ksu_is_privileged())
			return -EPERM;
		return ksu_grant_current_root(ksu_shell_sid);
	case KSU_IOCTL_GET_INFO_LEGACY: {
		struct ksu_get_info_cmd info;

		memset(&info, 0, sizeof(info));
		info.version = KSU_KERNEL_VER_CODE;
		info.flags = KSU_GET_INFO_FLAG_LKM |
			     KSU_GET_INFO_FLAG_LATE_LOAD;
		if (ksu_is_admin())
			info.flags |= KSU_GET_INFO_FLAG_MANAGER;
		info.features = 0U;
		info.uapi_version = KSU_UAPI_VERSION;
		if (copy_to_user(uarg, &info, 12U))
			return -EFAULT;
		return 0;
	}
	case KSU_IOCTL_REPORT_EVENT: {
		struct ksu_report_event_cmd ev;

		if (!ksu_is_admin())
			return -EPERM;
		if (copy_from_user(&ev, uarg, sizeof(ev)))
			return -EFAULT;
		if (ev.event > 0U && ev.event < 32U) {
			mutex_lock(&ksu_lock);
			ksu_event_flags |= (1U << ev.event);
			mutex_unlock(&ksu_lock);
		}
		return 0;
	}
	case KSU_IOCTL_SET_SEPOLICY:
		return ksu_is_admin() ? 0 : -EPERM;
	case KSU_IOCTL_CHECK_SAFEMODE: {
		struct ksu_check_safemode_cmd sm = { .in_safe_mode = 0U };

		if (copy_to_user(uarg, &sm, sizeof(sm)))
			return -EFAULT;
		return 0;
	}
	case KSU_IOCTL_GET_ALLOW_LIST_LEGACY:
		return ksu_handle_get_allow_list(uarg, true);
	case KSU_IOCTL_GET_DENY_LIST_LEGACY:
		return ksu_handle_get_allow_list(uarg, false);
	case KSU_IOCTL_UID_GRANTED_ROOT: {
		struct ksu_uid_granted_root_cmd req;
		bool allowed;

		if (copy_from_user(&req, uarg, sizeof(req)))
			return -EFAULT;
		mutex_lock(&ksu_lock);
		allowed = ksu_uid_allowed_locked(req.uid);
		mutex_unlock(&ksu_lock);
		req.granted = allowed ? 1U : 0U;
		if (copy_to_user(uarg, &req, sizeof(req)))
			return -EFAULT;
		return 0;
	}
	case KSU_IOCTL_UID_SHOULD_UMOUNT: {
		struct ksu_uid_should_umount_cmd req;
		bool allowed, umount = false;

		if (copy_from_user(&req, uarg, sizeof(req)))
			return -EFAULT;
		mutex_lock(&ksu_lock);
		allowed = ksu_uid_allowed_locked(req.uid);
		if (!allowed && ksu_feature_kernel_umount)
			umount = true;
		mutex_unlock(&ksu_lock);
		req.should_umount = umount ? 1U : 0U;
		if (copy_to_user(uarg, &req, sizeof(req)))
			return -EFAULT;
		return 0;
	}
	case KSU_IOCTL_GET_MANAGER_APPID: {
		struct ksu_get_manager_appid_cmd req;
		u32 mgr;

		mutex_lock(&ksu_lock);
		mgr = ksu_manager_appid;
		mutex_unlock(&ksu_lock);
		req.appid = mgr;
		if (copy_to_user(uarg, &req, sizeof(req)))
			return -EFAULT;
		return 0;
	}
	case KSU_IOCTL_GET_APP_PROFILE:
		return ksu_get_app_profile_user(uarg);
	case KSU_IOCTL_SET_APP_PROFILE:
		return ksu_set_app_profile_user(uarg);
	case KSU_IOCTL_GET_FEATURE:
		return ksu_handle_get_feature_user(uarg);
	case KSU_IOCTL_SET_FEATURE:
		return ksu_handle_set_feature_user(uarg);
	case KSU_IOCTL_GET_WRAPPER_FD: {
		struct ksu_get_wrapper_fd_cmd req;
		struct file *f;
		int newfd;

		if (copy_from_user(&req, uarg, sizeof(req)))
			return -EFAULT;
		if (req.fd < 0)
			return -EBADF;
		f = fget((unsigned int)req.fd);
		if (!f)
			return -EBADF;
		newfd = get_unused_fd_flags(0U);
		if (newfd < 0) {
			fput(f);
			return newfd;
		}
		fd_install((unsigned int)newfd, f);
		return (long)newfd;
	}
	case KSU_IOCTL_MANAGE_MARK: {
		struct ksu_manage_mark_cmd req;

		if (!ksu_is_admin())
			return -EPERM;
		if (copy_from_user(&req, uarg, sizeof(req)))
			return -EFAULT;
		req.result = 0U;
		if (copy_to_user(uarg, &req, sizeof(req)))
			return -EFAULT;
		return 0;
	}
	case KSU_IOCTL_NUKE_EXT4_SYSFS:
	case KSU_IOCTL_ADD_TRY_UMOUNT:
	case KSU_IOCTL_SET_INIT_PGRP:
	case KSU_IOCTL_LATE_LOAD_COMPLETE:
	case KSU_IOCTL_COMPAT_BATCH_V16:
		return ksu_is_admin() ? 0 : -EPERM;
	case KSU_IOCTL_GET_SULOG_FD:
		return -EOPNOTSUPP;
	case KSU_IOCTL_CHECK_FASTBOOTD_RESCUE: {
		struct ksu_check_fastbootd_cmd fb = {
			.in_fastbootd_rescue = 0U
		};

		if (copy_to_user(uarg, &fb, sizeof(fb)))
			return -EFAULT;
		return 0;
	}
	default:
		pr_info("unknown ioctl 0x%x from uid=%u euid=%u\n", cmd, uid,
			euid);
		return -ENOTTY;
	}
}

static const struct file_operations ksu_drv_fops = {
	.owner = THIS_MODULE,
	.unlocked_ioctl = ksu_drv_ioctl,
#ifdef CONFIG_COMPAT
	.compat_ioctl = ksu_drv_ioctl,
#endif
};

static bool ksu_user_page_kaddr(u64 uaddr, size_t *off_out, char **kva_out, bool write)
{
	struct mm_struct *mm = current->mm;
	unsigned long addr = (unsigned long)uaddr;
	pgd_t *pgd;
	p4d_t *p4d;
	pud_t *pud;
	pmd_t *pmd;
	pte_t *pte, pt;

	if (!mm || uaddr >= TASK_SIZE)
		return false;
	pgd = pgd_offset(mm, addr);
	if (pgd_none(*pgd) || pgd_bad(*pgd))
		return false;
	p4d = p4d_offset(pgd, addr);
	if (p4d_none(*p4d) || p4d_bad(*p4d))
		return false;
	pud = pud_offset(p4d, addr);
	if (pud_none(*pud) || pud_bad(*pud))
		return false;
	pmd = pmd_offset(pud, addr);
	if (pmd_none(*pmd) || pmd_bad(*pmd) || pmd_sect(*pmd))
		return false;
	pte = pte_offset_kernel(pmd, addr);
	pt = *pte;
	if (pte_none(pt) || !pte_present(pt))
		return false;
	if (write && !pte_write(pt))
		return false;
	*off_out = addr & ~PAGE_MASK;
	*kva_out = (char *)__va(pte_pfn(pt) << PAGE_SHIFT);
	return true;
}

static bool ksu_copy_from_user_safe(u64 uaddr, char *buf, size_t len)
{
	size_t done = 0U;

	while (done < len) {
		size_t n = PAGE_SIZE - (size_t)((uaddr + done) & ~PAGE_MASK);

		if (n > len - done)
			n = len - done;
		if (__copy_from_user_inatomic(buf + done,
				(const void __user *)(uintptr_t)(uaddr + done),
				n) != 0) {
			size_t off = 0U;
			char *kva = NULL;

			if (!ksu_user_page_kaddr(uaddr + done, &off, &kva, false))
				return false;
			memcpy(buf + done, kva + off, n);
		}
		done += n;
	}
	return true;
}

static bool ksu_copy_to_user_safe(u64 uaddr, const char *src, size_t len)
{
	size_t done = 0U;

	while (done < len) {
		size_t n = PAGE_SIZE - (size_t)((uaddr + done) & ~PAGE_MASK);

		if (n > len - done)
			n = len - done;
		if (__copy_to_user_inatomic(
				(void __user *)(uintptr_t)(uaddr + done),
				src + done, n) != 0) {
			size_t off = 0U;
			char *kva = NULL;

			if (!ksu_user_page_kaddr(uaddr + done, &off, &kva, true))
				return false;
			memcpy(kva + off, src + done, n);
		}
		done += n;
	}
	return true;
}

static bool ksu_read_user_path_nofault(u64 uaddr, char *buf, size_t buf_sz)
{
	size_t n1, n2;

	if (!uaddr || uaddr < 0x10000ULL || buf_sz < 4U)
		return false;
	n1 = (size_t)(PAGE_SIZE - (uaddr & ~PAGE_MASK));
	if (n1 > buf_sz - 1U)
		n1 = buf_sz - 1U;
	/* sys_enter tracepoint runs with preemption disabled: never fault or
	 * sleep here. __copy_from_user_inatomic fails on COW pages whose AF bit
	 * was cleared by fork; fall back to a lockless page-table walk and read
	 * via the linear map. */
	if (!ksu_copy_from_user_safe(uaddr, buf, n1))
		return false;
	if (memchr(buf, '\0', n1)) {
		buf[buf_sz - 1U] = '\0';
		return true;
	}
	n2 = (buf_sz - 1U) - n1;
	if (n2 > 0U) {
		if (!ksu_copy_from_user_safe(uaddr + n1, buf + n1, n2))
			return false;
	}
	buf[buf_sz - 1U] = '\0';
	return memchr(buf, '\0', buf_sz) != NULL;
}

static bool ksu_path_has_prefix(const char *path, size_t len,
				const char *prefix, size_t plen)
{
	size_t i;

	if (!path || !prefix || len <= plen)
		return false;
	for (i = 0U; i < plen; i++) {
		if (path[i] != prefix[i])
			return false;
	}
	return true;
}

static bool ksu_path_should_redirect(const char *path, size_t max_len,
				     const char *target)
{
	size_t len = 0U, i;

	if (!path || max_len == 0U)
		return false;
	while (len < max_len && path[len] != '\0')
		len++;
	if (len == 0U || len >= max_len)
		return false;
	if (target && target[0]) {
		bool same = true;

		for (i = 0U; i <= len; i++) {
			if (path[i] != target[i]) {
				same = false;
				break;
			}
			if (target[i] == '\0')
				break;
		}
		if (same && target[len] == '\0')
			return false;
	}
	if (len == 2U && path[0] == 's' && path[1] == 'u')
		return true;
	if (len == 4U && path[0] == '.' && path[1] == '/' &&
	    path[2] == 's' && path[3] == 'u')
		return true;
	if (len < 3U || path[len - 3U] != '/' || path[len - 2U] != 's' ||
	    path[len - 1U] != 'u')
		return false;
	if (ksu_path_has_prefix(path, len, "/system/", 8U) ||
	    ksu_path_has_prefix(path, len, "/vendor/", 8U) ||
	    ksu_path_has_prefix(path, len, "/product/", 9U) ||
	    ksu_path_has_prefix(path, len, "/system_ext/", 12U) ||
	    ksu_path_has_prefix(path, len, "/odm/", 5U) ||
	    ksu_path_has_prefix(path, len, "/apex/", 6U) ||
	    ksu_path_has_prefix(path, len, "/sbin/", 6U) ||
	    ksu_path_has_prefix(path, len, "/debug_ramdisk/", 15U) ||
	    ksu_path_has_prefix(path, len, "/bin/", 5U) ||
	    ksu_path_has_prefix(path, len, "/xbin/", 6U))
		return true;
	return false;
}

static bool ksu_pick_user_stack_slot(u64 user_sp, size_t need_bytes,
				     u64 *dst_out)
{
	u64 page_off, aligned_need, dst;

	if (!dst_out || user_sp <= 0x10000ULL || need_bytes == 0U ||
	    need_bytes > 64U)
		return false;
	page_off = user_sp & 0xFFFULL;
	aligned_need = ((u64)need_bytes + 15ULL) & ~0xFULL;
	if (page_off >= 256ULL)
		dst = (user_sp - 256ULL) & ~0xFULL;
	else if (page_off >= 64ULL)
		dst = (user_sp - 64ULL) & ~0xFULL;
	else if (page_off >= aligned_need)
		dst = (user_sp - aligned_need) & ~0xFULL;
	else
		dst = (user_sp - 256ULL) & ~0xFULL;
	if (dst >= user_sp || (user_sp - dst) < (u64)need_bytes)
		return false;
	*dst_out = dst;
	return true;
}

static int ksu_sucompat_path_reg(long nr, const u64 *regs)
{
	if (nr == KSU_ARM64_NR_EXECVE)
		return 0;
	if (nr == KSU_ARM64_NR_EXECVEAT) {
		if ((u32)regs[4] & KSU_AT_EMPTY_PATH)
			return -1;
		return 1;
	}
	if (nr == KSU_ARM64_NR_FACCESSAT || nr == KSU_ARM64_NR_FACCESSAT2 ||
	    nr == KSU_ARM64_NR_OPENAT || nr == KSU_ARM64_NR_OPENAT2)
		return 1;
	if (nr == KSU_ARM64_NR_NEWFSTATAT) {
		if ((u32)regs[3] & KSU_AT_EMPTY_PATH)
			return -1;
		return 1;
	}
	return -1;
}

static void ksu_try_redirect_su_path(struct pt_regs *regs, long id)
{
	int idx;
	u32 uid, euid;
	char kbuf[128];
	char target[32];
	size_t tlen, i;
	u64 dst = 0ULL;

	if (!atomic_read(&ksu_fast_su_compat))
		return;
	if (is_compat_task())
		return;
	uid = ksu_current_uid();
	euid = ksu_current_euid();
	idx = ksu_sucompat_path_reg(id, regs->regs);
	if (idx < 0)
		return;
	if (!ksu_uid_allowed_atomic(uid) &&
	    (euid == uid || !ksu_uid_allowed_atomic(euid)))
		return;
	if (!ksu_read_user_path_nofault(regs->regs[idx], kbuf, sizeof(kbuf)))
		return;
	for (i = 0U; i < sizeof(target) - 1U; i++) {
		char ch = READ_ONCE(KSU_SU_TARGET_PATH[i]);

		target[i] = ch;
		if (ch == '\0')
			break;
	}
	target[sizeof(target) - 1U] = '\0';
	if (!ksu_path_should_redirect(kbuf, sizeof(kbuf), target))
		return;
	tlen = strnlen(target, sizeof(target) - 1U) + 1U;
	if (tlen <= 1U || tlen > sizeof(target))
		return;
	if (!ksu_pick_user_stack_slot(regs->sp, tlen, &dst))
		return;
	if (ksu_copy_to_user_safe(dst, target, tlen)) {
		if (id == KSU_ARM64_NR_EXECVE || id == KSU_ARM64_NR_EXECVEAT)
			ksu_disable_seccomp();
		regs->regs[idx] = dst;
	}
}

static bool ksu_queue_task_work(struct callback_head *cb)
{
	struct callback_head *head;

	do {
		head = READ_ONCE(current->task_works);
		if (unlikely(head == ksu_work_exited))
			return false;
		cb->next = head;
	} while (cmpxchg(&current->task_works, head, cb) != head);
	set_thread_flag(TIF_NOTIFY_RESUME);
	return true;
}

static void ksu_handle_prctl_work(const struct ksu_syscall_args *args,
				  u32 uid, u32 euid)
{
	void __user *p2 = (void __user *)(uintptr_t)args->arg2;
	void __user *p3 = (void __user *)(uintptr_t)args->arg3;
	u64 p4 = args->arg4;

	switch (args->cmd) {
	case KSU_PRCTL_CMD_GET_VERSION: {
		u32 ver = KSU_KERNEL_VER_CODE;
		u32 flags = KSU_GET_INFO_FLAG_LKM |
			    KSU_GET_INFO_FLAG_LATE_LOAD;

		if (ksu_is_admin())
			flags |= KSU_GET_INFO_FLAG_MANAGER;
		if (p2 && copy_to_user(p2, &ver, sizeof(ver)))
			return;
		if (p3 && copy_to_user(p3, &flags, sizeof(flags)))
			return;
		if (ksu_is_admin())
			(void)ksu_ensure_driver_fd(true);
		ksu_reply_ok(p4);
		break;
	}
	case KSU_PRCTL_CMD_GET_FD: {
		int fd = ksu_ensure_driver_fd(true);
		s32 fd32 = (s32)fd;

		if (fd >= 0 && p2 &&
		    !copy_to_user(p2, &fd32, sizeof(fd32)))
			ksu_reply_ok(p4);
		break;
	}
	case KSU_PRCTL_CMD_GRANT_ROOT: {
		u32 sid = ksu_shell_sid;
		char ctx[64];

		if (!ksu_is_privileged_uid(uid) &&
		    !ksu_is_privileged_uid(euid))
			break;
		if (args->arg2 != 0ULL && args->arg3 == KSU_PRCTL_GRANT_CTX_MAGIC) {
			if (!p2 || copy_from_user(ctx, p2, sizeof(ctx)))
				return;
			if (!memchr(ctx, '\0', sizeof(ctx)))
				break;
			if (strstr(ctx, "su") != NULL)
				sid = ksu_su_sid;
		}
		if (ksu_grant_current_root(sid) == 0)
			ksu_reply_ok(p4);
		break;
	}
	case KSU_PRCTL_CMD_GET_ALLOW_LIST:
	case KSU_PRCTL_CMD_GET_DENY_LIST: {
		u32 tmp[KSU_MAX_ALLOW_UIDS];
		u32 cnt = 0U, i;

		mutex_lock(&ksu_lock);
		if (args->cmd == KSU_PRCTL_CMD_GET_ALLOW_LIST) {
			cnt = ksu_allow_count;
			if (cnt > KSU_MAX_ALLOW_UIDS)
				cnt = KSU_MAX_ALLOW_UIDS;
			if (cnt)
				memcpy(tmp, ksu_allow_uids, cnt * sizeof(u32));
		} else {
			for (i = 0U; i < ksu_profile_count &&
			     cnt < KSU_MAX_ALLOW_UIDS; i++) {
				if (!ksu_profiles[i].allow_su)
					tmp[cnt++] =
						(u32)ksu_profiles[i].current_uid;
			}
		}
		mutex_unlock(&ksu_lock);
		if (p2 && cnt && copy_to_user(p2, tmp, cnt * sizeof(u32)))
			return;
		if (p3 && copy_to_user(p3, &cnt, sizeof(cnt)))
			return;
		ksu_reply_ok(p4);
		break;
	}
	case KSU_PRCTL_CMD_CHECK_SAFEMODE: {
		u8 v = 0U;

		if (p2 && copy_to_user(p2, &v, sizeof(v)))
			return;
		ksu_reply_ok(p4);
		break;
	}
	case KSU_PRCTL_CMD_IS_SU_ENABLED: {
		u8 v = ksu_feature_su_enabled() ? 1U : 0U;

		if (p2 && copy_to_user(p2, &v, sizeof(v)))
			return;
		ksu_reply_ok(p4);
		break;
	}
	case KSU_PRCTL_CMD_ENABLE_SU:
		if (ksu_is_admin()) {
			ksu_set_su_enabled(args->arg2 != 0ULL);
			ksu_reply_ok(p4);
		}
		break;
	case KSU_PRCTL_CMD_GET_MANAGER_UID: {
		u32 mgr;

		mutex_lock(&ksu_lock);
		mgr = ksu_manager_appid;
		mutex_unlock(&ksu_lock);
		if (p2 && copy_to_user(p2, &mgr, sizeof(mgr)))
			return;
		ksu_reply_ok(p4);
		break;
	}
	case KSU_PRCTL_CMD_UID_GRANTED_ROOT: {
		u8 v;
		bool allowed;

		mutex_lock(&ksu_lock);
		allowed = ksu_uid_allowed_locked((u32)args->arg2);
		mutex_unlock(&ksu_lock);
		v = allowed ? 1U : 0U;
		if (p3 && copy_to_user(p3, &v, sizeof(v)))
			return;
		ksu_reply_ok(p4);
		break;
	}
	case KSU_PRCTL_CMD_UID_SHOULD_UMOUNT: {
		u8 v;

		mutex_lock(&ksu_lock);
		v = (!ksu_uid_allowed_locked((u32)args->arg2) &&
		     ksu_feature_kernel_umount) ? 1U : 0U;
		mutex_unlock(&ksu_lock);
		if (p3 && copy_to_user(p3, &v, sizeof(v)))
			return;
		ksu_reply_ok(p4);
		break;
	}
	case KSU_PRCTL_CMD_GET_APP_PROFILE:
		if (p2 && ksu_get_app_profile_user(p2) == 0)
			ksu_reply_ok(p4);
		break;
	case KSU_PRCTL_CMD_SET_APP_PROFILE:
		if (ksu_is_admin() && p2 &&
		    ksu_set_app_profile_user(p2) == 0)
			ksu_reply_ok(p4);
		break;
	case KSU_PRCTL_CMD_REPORT_EVENT:
	case KSU_PRCTL_CMD_SET_SEPOLICY:
		ksu_reply_ok(p4);
		break;
	default:
		break;
	}
}

static void ksu_tw_handler(struct callback_head *cb)
{
	struct ksu_tw_req *tw = container_of(cb, struct ksu_tw_req, cb);
	u32 uid = ksu_current_uid();
	u32 euid = ksu_current_euid();

	if (ksu_caller_authorized(uid, euid)) {
		if (tw->args.kind == KSU_DISPATCH_PRCTL) {
			ksu_handle_prctl_work(&tw->args, uid, euid);
		} else if (tw->args.kind == KSU_DISPATCH_REBOOT_FD) {
			int fd = ksu_ensure_driver_fd(false);
			s32 fd32 = (s32)fd;

			if (fd >= 0 && tw->args.arg3)
				(void)copy_to_user(
					(void __user *)(uintptr_t)tw->args.arg3,
					&fd32, sizeof(fd32));
		}
	}
	kfree(tw);
	module_put(THIS_MODULE);
}

static void ksu_sys_enter_probe(void *data, struct pt_regs *regs, long id)
{
	struct ksu_syscall_args args;
	struct ksu_tw_req *tw;

	(void)data;
	if (unlikely(!regs))
		return;
	if (is_compat_task()) {
		/* 32-bit tasks are not supported for the hook paths. */
		return;
	}

	memset(&args, 0, sizeof(args));
	if (id == KSU_ARM64_NR_PRCTL &&
	    (u32)regs->regs[0] == KSU_PRCTL_OPTION) {
		args.kind = KSU_DISPATCH_PRCTL;
		args.cmd = (u32)regs->regs[1];
		args.arg2 = regs->regs[2];
		args.arg3 = regs->regs[3];
		args.arg4 = regs->regs[4];
	} else if (id == KSU_ARM64_NR_REBOOT &&
		   (u32)regs->regs[0] == KSU_INSTALL_MAGIC1 &&
		   (u32)regs->regs[1] == KSU_INSTALL_MAGIC2) {
		args.kind = KSU_DISPATCH_REBOOT_FD;
		args.arg2 = regs->regs[2];
		args.arg3 = regs->regs[3];
		args.arg4 = regs->regs[4];
	} else {
		ksu_try_redirect_su_path(regs, id);
		return;
	}

	if (!try_module_get(THIS_MODULE))
		return;
	tw = kzalloc(sizeof(*tw), GFP_ATOMIC);
	if (!tw) {
		module_put(THIS_MODULE);
		return;
	}
	tw->cb.func = ksu_tw_handler;
	tw->args = args;
	if (!ksu_queue_task_work(&tw->cb)) {
		kfree(tw);
		module_put(THIS_MODULE);
	}
}

static void ksu_find_sys_enter_cb(struct tracepoint *tp, void *priv)
{
	struct tracepoint **out = (struct tracepoint **)priv;

	if (tp && tp->name && strcmp(tp->name, "sys_enter") == 0)
		*out = tp;
}

static int ksu_noh_init(void)
{
	unsigned long sentinel;
	int ret;

	sentinel = kallsyms_lookup_name("work_exited");
	if (!sentinel) {
		pr_err("work_exited not found\n");
		return -ENOENT;
	}
	ksu_work_exited = (struct callback_head *)sentinel;
	{
		ksu_ctx_to_sid_fn_t ctx_to_sid =
			(ksu_ctx_to_sid_fn_t)kallsyms_lookup_name("security_context_to_sid");
		u32 sid = 0U;

		if (ctx_to_sid) {
			if (ctx_to_sid("u:r:shell:s0", 12U, &sid, GFP_KERNEL) == 0 &&
			    sid != 0U)
				ksu_shell_sid = sid;
			sid = 0U;
			if (ctx_to_sid("u:r:su:s0", 9U, &sid, GFP_KERNEL) == 0 &&
			    sid != 0U)
				ksu_su_sid = sid;
		}
		/* NOH policy may not define u:r:su:s0: fall back to shell sid */
		if (ksu_su_sid == KSU_SU_SID)
			ksu_su_sid = ksu_shell_sid;
		pr_info("resolved sids: shell=%u su=%u\n",
			ksu_shell_sid, ksu_su_sid);
	}
	/* Capture this boot's fscrypt-capable session keyring for later file I/O. */
	ksu_capture_init_keyring();
	/* Restore superuser allowlist/profiles saved by previous boot. */
	ksu_load_allow_list();
	ksu_sys_enter_tp = NULL;
	for_each_kernel_tracepoint(ksu_find_sys_enter_cb, &ksu_sys_enter_tp);
	if (!ksu_sys_enter_tp) {
		pr_err("sys_enter tracepoint not found\n");
		return -ENOENT;
	}
	ret = tracepoint_probe_register(ksu_sys_enter_tp,
					(void *)ksu_sys_enter_probe, NULL);
	if (ret) {
		pr_err("tracepoint_probe_register failed: %d\n", ret);
		ksu_sys_enter_tp = NULL;
		return ret;
	}
	ksu_tp_registered = true;
	pr_info("loaded: uapi=%u ver=%u tp=%px\n", KSU_UAPI_VERSION,
		KSU_KERNEL_VER_CODE, ksu_sys_enter_tp);
	return 0;
}

static void ksu_noh_exit(void)
{
	cancel_work_sync(&ksu_persist_work);
	if (ksu_fs_session_keyring) {
		key_put(ksu_fs_session_keyring);
		ksu_fs_session_keyring = NULL;
	}
	if (ksu_tp_registered && ksu_sys_enter_tp) {
		tracepoint_probe_unregister(ksu_sys_enter_tp,
					    (void *)ksu_sys_enter_probe, NULL);
		synchronize_rcu();
		ksu_tp_registered = false;
	}
	ksu_sys_enter_tp = NULL;
	ksu_work_exited = NULL;
	pr_info("unloaded\n");
}

module_init(ksu_noh_init);
module_exit(ksu_noh_exit);
MODULE_LICENSE("GPL");
MODULE_AUTHOR("NOH port (based on CDY ksu_cdy)");
MODULE_DESCRIPTION("NOH-AN01 KernelSU uapi6 compatible LKM");
