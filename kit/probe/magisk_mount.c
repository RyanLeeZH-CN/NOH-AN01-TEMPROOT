/*
 * magisk_mount.c — NOH-AN01 "Magisk 式" su 注入（临时 root）
 *
 * 1) setns(/proc/1/ns/mnt) 进入 init 的挂载命名空间（mount 可传播到 adb shell 与各 app）
 * 2) 准备 upperdir/workdir，把 su 客户端放进 upperdir
 *    - 首选 /data/adb/magisk/ovl/... 作为 upper（NOH 的 f2fs 被 overlayfs 判定不支持作 upperdir）
 *    - 失败则退回：在该路径上挂一个小 tmpfs，用 tmpfs 里的目录作 upperdir
 * 3) 用 overlayfs 覆盖 /system/bin：lower=原目录，upper 只有 su
 * 4) 自检：stat/open/fork+exec /system/bin/sh，结果写 /data/local/tmp/magisk_mount.log（0666）
 */
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <sched.h>
#include <stdarg.h>
#include <stdio.h>
#include <string.h>
#include <sys/mount.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <unistd.h>

static void slog(const char *fmt, ...) {
  int fd = open("/data/local/tmp/magisk_mount.log", O_WRONLY | O_CREAT | O_APPEND, 0666);
  if (fd < 0) return;
  fchmod(fd, 0666);
  char b[1024];
  va_list ap;
  va_start(ap, fmt);
  int n = vsnprintf(b, sizeof(b), fmt, ap);
  va_end(ap);
  if (n > 0) {
    ssize_t w = write(fd, b, (size_t)n);
    (void)w;
  }
  close(fd);
}

static void dump_kmsg(const char *tag) {
  int kfd = open("/dev/kmsg", O_RDONLY | O_NONBLOCK);
  if (kfd < 0) { slog("[%s] kmsg open errno=%d\n", tag, errno); return; }
  int of = open("/data/local/tmp/mm_kmsg.txt", O_WRONLY | O_CREAT | O_APPEND, 0666);
  if (of >= 0) fchmod(of, 0666);
  char buf[4096];
  int cnt = 0;
  for (;;) {
    ssize_t n = read(kfd, buf, sizeof(buf));
    if (n <= 0) break;
    if (of >= 0) {
      ssize_t w = write(of, buf, (size_t)n);
      (void)w;
    }
    cnt++;
  }
  close(kfd);
  if (of >= 0) {
    char m[96];
    int l = snprintf(m, sizeof(m), "\n=== %s end cnt=%d ===\n", tag, cnt);
    ssize_t w = write(of, m, (size_t)l);
    (void)w;
    close(of);
  }
}

static void mkdir_p(const char *path, mode_t mode) {
  char tmp[512];
  snprintf(tmp, sizeof(tmp), "%s", path);
  for (char *p = tmp + 1; *p; p++) {
    if (*p == '/') {
      *p = 0;
      mkdir(tmp, mode);
      *p = '/';
    }
  }
  mkdir(tmp, mode);
}

static int copy_file(const char *src, const char *dst, mode_t mode) {
  int in = open(src, O_RDONLY);
  if (in < 0) return -1;
  int out = open(dst, O_WRONLY | O_CREAT | O_TRUNC, mode);
  if (out < 0) { close(in); return -1; }
  char buf[65536];
  ssize_t n;
  while ((n = read(in, buf, sizeof(buf))) > 0) {
    ssize_t off = 0;
    while (off < n) {
      ssize_t w = write(out, buf + off, (size_t)(n - off));
      if (w <= 0) break;
      off += w;
    }
  }
  close(in);
  close(out);
  chmod(dst, mode);
  return 0;
}

static int try_overlay(const char *dir, const char *up, const char *work, const char *su_src) {
  char su_dst[400], opts[1200];
  snprintf(su_dst, sizeof(su_dst), "%s/su", up);
  if (copy_file(su_src, su_dst, 0755) != 0) return -1;
  snprintf(opts, sizeof(opts), "lowerdir=%s,upperdir=%s,workdir=%s", dir, up, work);
  if (mount("overlay", dir, "overlay", 0, opts) != 0) return -1;
  return 0;
}

static int mount_su_overlay(const char *dir, const char *tag, const char *su_src) {
  char up[300], work[300], tbase[300], tup[400], twork[400];
  snprintf(up, sizeof(up), "/data/adb/magisk/ovl/%s_up", tag);
  snprintf(work, sizeof(work), "/data/adb/magisk/ovl/%s_work", tag);
  mkdir_p(up, 0755);
  mkdir_p(work, 0755);
  chmod(up, 0755); chmod(work, 0755);
  if (try_overlay(dir, up, work, su_src) == 0) {
    printf("[magisk_mount] overlay mounted on %s (upper=%s)\n", dir, up);
    slog("overlay on %s via /data upper ok\n", dir);
    return 0;
  }
  slog("overlay on %s via /data upper failed errno=%d (%s), trying tmpfs\n", dir, errno, strerror(errno));
  printf("[magisk_mount] /data upper rejected (%s), trying tmpfs upper...\n", strerror(errno));
  snprintf(tbase, sizeof(tbase), "/data/adb/magisk/ovl/%s_tmpfs", tag);
  mkdir_p(tbase, 0755);
  if (mount("tmpfs", tbase, "tmpfs", 0, "size=8M,mode=755") != 0) {
    slog("tmpfs mount at %s failed errno=%d (%s)\n", tbase, errno, strerror(errno));
    printf("[magisk_mount] tmpfs mount at %s failed: %s\n", tbase, strerror(errno));
    return -1;
  }
  snprintf(tup, sizeof(tup), "%s/up", tbase);
  snprintf(twork, sizeof(twork), "%s/work", tbase);
  mkdir_p(tup, 0755);
  mkdir_p(twork, 0755);
  chmod(tbase, 0755); chmod(tup, 0755); chmod(twork, 0755);
  if (try_overlay(dir, tup, twork, su_src) != 0) {
    slog("tmpfs-upper overlay on %s failed errno=%d (%s)\n", dir, errno, strerror(errno));
    printf("[magisk_mount] tmpfs-upper overlay on %s failed: %s\n", dir, strerror(errno));
    return -1;
  }
  slog("overlay on %s via tmpfs upper ok\n", dir);
  printf("[magisk_mount] overlay mounted on %s (tmpfs upper=%s)\n", dir, tup);
  return 0;
}

int main(int argc, char **argv) {
  const char *su_src = (argc > 1 && argv[1][0]) ? argv[1] : "/data/local/tmp/nohsu";
  umask(022);  /* app 进程的 umask 可能是 077：upperdir 会变成 0700，导致 uid=2000 的 adbd shell 无法执行 /system/bin/sh */
  slog("---- magisk_mount start argc=%d src=%s\n", argc, su_src);

  int nfd = open("/proc/1/ns/mnt", O_RDONLY);
  if (nfd >= 0) {
    if (setns(nfd, CLONE_NEWNS) != 0) {
      slog("setns failed errno=%d (%s)\n", errno, strerror(errno));
      printf("[magisk_mount] setns(/proc/1/ns/mnt) failed: %s\n", strerror(errno));
    } else {
      slog("setns to init mnt ns ok\n");
      printf("[magisk_mount] joined init mount namespace\n");
      /* setns only switches mnt_ns, not fs->root (still points into the old app namespace tree).
       * chroot to init's root so path resolution / mounts land in init's mount tree. */
      if (chroot("/proc/1/root") == 0) {
        chdir("/");
        slog("chroot(/proc/1/root)+chdir(/) ok\n");
      } else {
        slog("chroot(/proc/1/root) failed errno=%d (%s)\n", errno, strerror(errno));
      }
    }
    close(nfd);
  } else {
    slog("open /proc/1/ns/mnt failed errno=%d\n", errno);
    printf("[magisk_mount] open /proc/1/ns/mnt failed: %s\n", strerror(errno));
  }

  mkdir_p("/data/adb", 0755);
  mkdir_p("/data/adb/modules", 0755);
  mkdir_p("/data/adb/magisk", 0755);
  mkdir_p("/data/adb/magisk/ovl", 0755);
  copy_file(su_src, "/data/adb/magisk/su", 0755);

  const char *dirs[1] = {"/system/bin"};
  const char *tags[1] = {"bin"};
  for (int i = 0; i < 1; i++) {
    struct stat st;
    if (stat(dirs[i], &st) != 0 || !S_ISDIR(st.st_mode)) {
      slog("skip %s (not dir errno=%d)\n", dirs[i], errno);
      continue;
    }
    char su_path[300];
    snprintf(su_path, sizeof(su_path), "%s/su", dirs[i]);
    if (access(su_path, X_OK) == 0) {
      slog("%s already has su, skip\n", dirs[i]);
      printf("[magisk_mount] %s already has su, skip\n", dirs[i]);
      continue;
    }
    mount_su_overlay(dirs[i], tags[i], su_src);
  }

  /* 自检 + 日志 */
  {
    char lk[128] = {0};
    ssize_t n = readlink("/proc/self/ns/mnt", lk, sizeof(lk) - 1);
    slog("self ns=%s uid=%d\n", n > 0 ? lk : "?", (int)getuid());
    struct stat stt;
    int rs = stat("/system/bin/sh", &stt);
    slog("stat /system/bin/sh r=%d mode=%o errno=%d\n", rs, rs == 0 ? stt.st_mode : 0, errno);
    int fd = open("/system/bin/sh", O_RDONLY);
    slog("open /system/bin/sh r=%d errno=%d\n", fd, errno);
    if (fd >= 0) close(fd);
    pid_t p = fork();
    if (p == 0) {
      int of = open("/data/local/tmp/inner_sh.txt", O_WRONLY | O_CREAT | O_TRUNC, 0666);
      if (of >= 0) { fchmod(of, 0666); dup2(of, 1); dup2(of, 2); }
      execl("/system/bin/sh", "sh", "-c", "echo INNER_SH_OK", (char *)0);
      if (of >= 0) {
        char m[128];
        int l = snprintf(m, sizeof(m), "EXECL_ERR=%d (%s)\n", errno, strerror(errno));
        ssize_t w = write(of, m, (size_t)l);
        (void)w;
      }
      dump_kmsg("child_execl_fail");
      _exit(111);
    }
    int wst = 0;
    waitpid(p, &wst, 0);
    slog("exec /system/bin/sh status=%d exited=%d exitcode=%d sig=%d\n", wst, WIFEXITED(wst),
         WIFEXITED(wst) ? WEXITSTATUS(wst) : -1, WIFSIGNALED(wst) ? WTERMSIG(wst) : 0);
    dump_kmsg("after_exec_test");
  }

  if (access("/system/bin/su", X_OK) == 0) {
    printf("[magisk_mount] OK: /system/bin/su is ready\n");
    return 0;
  }
  printf("[magisk_mount] FAIL: /system/bin/su not visible (%s)\n", strerror(errno));
  return 1;
}
