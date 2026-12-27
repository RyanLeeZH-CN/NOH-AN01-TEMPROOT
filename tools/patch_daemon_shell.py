# -*- coding: utf-8 -*-
import io
p = r'D:\AI Project\NOH-AN01-Kit\probe\stage5.c'
s = io.open(p, encoding='utf-8').read()
anchor = "    if (n == 0) { close(c); continue; }\n    pid_t p = fork();"
assert anchor in s, "anchor not found"
ins = '''    if (n == 0) { close(c); continue; }
    if (strcmp(cmd, "!SHELL") == 0) {
      /* Magisk-style interactive su shell: run /system/bin/sh with the socket as stdio */
      pid_t sp = fork();
      if (sp == 0) {
        dup2(c, 0); dup2(c, 1); dup2(c, 2);
        if (c > 2) close(c);
        close(srv);
        char *const av[] = {"/system/bin/sh", NULL};
        char *const ev[] = {"PATH=/system/bin:/system/xbin:/vendor/bin:/data/local/tmp",
                            "HOME=/data/local/tmp", "TERM=xterm", NULL};
        execve("/system/bin/sh", av, ev);
        _exit(127);
      }
      if (sp > 0) { int st = 0; waitpid(sp, &st, 0); }
      close(c);
      continue;
    }
    pid_t p = fork();'''
s = s.replace(anchor, ins, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('daemon !SHELL added')
