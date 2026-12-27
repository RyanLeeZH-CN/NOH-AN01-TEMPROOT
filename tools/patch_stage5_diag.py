# -*- coding: utf-8 -*-
import io
p = r'D:\AI Project\NOH-AN01-Kit\probe\stage5.c'
s = io.open(p, encoding='utf-8').read()

# 1) v13 pre-perm block guarded
old = """            /* ---------- v13: 能力/pid 实测探针（permissive 前） ---------- */
            {
              uint32_t tpid_chk = 0xdeadbeef;"""
new = """            /* ---------- v13: 能力/pid 实测探针（permissive 前；仅 STAGE6_DIAG=1 时跑） ---------- */
            if (getenv("STAGE6_DIAG")) {
              uint32_t tpid_chk = 0xdeadbeef;"""
assert old in s
s = s.replace(old, new, 1)

# 2) v13 post-perm block guarded
old = """              /* ---------- v13: 能力/pid 实测探针（permissive 后） + kmsg 扫描 ---------- */
              {"""
new = """              /* ---------- v13: 能力/pid 实测探针（permissive 后） + kmsg 扫描；仅 STAGE6_DIAG=1 时跑 ---------- */
              if (getenv("STAGE6_DIAG")) {"""
assert old in s
s = s.replace(old, new, 1)

# 3) v12 test block guarded (NOH_APP mode skips)
old = """              /* ---------- v12：fork + exec 子进程测试（copy_process -> hkip_init_task 给子进程登记位图） ---------- */
              {"""
new = """              /* ---------- v12：fork + exec 子进程测试（copy_process -> hkip_init_task 给子进程登记位图） ----------
               * 注意：app 域 seccomp 会 SIGSYS 杀未白名单 syscall（如 chmod? setgroups），NOH_APP=1 模式跳过此诊断块 */
              if (!getenv("NOH_APP")) {"""
assert old in s
s = s.replace(old, new, 1)

# 4) marker after daemon ready
old = """              LOG("[+] v11: done; keeping process alive (pid=0, payload page + hfd held)");
              for (;;) sleep(600);"""
new = """              LOG("[+] NOH_ROOT_READY socket=%s", ROOT_SOCK_PATH);
              LOG("[+] v11: done; keeping process alive (pid=0, payload page + hfd held)");
              for (;;) sleep(600);"""
assert old in s
s = s.replace(old, new, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('stage5.c diag-guard patched')
