# -*- coding: utf-8 -*-
import io

# 1) stage5.c daemon: read 1 byte at a time so !SHELL line doesn't over-read into shell stdin
p = r'D:\AI Project\NOH-AN01-Kit\probe\stage5.c'
s = io.open(p, encoding='utf-8').read()
old = """    char cmd[8192];
    size_t n = 0;
    for (;;) {
      if (n + 1 >= sizeof(cmd)) break;
      ssize_t r = read(c, cmd + n, sizeof(cmd) - 1 - n);
      if (r <= 0) break;
      n += (size_t)r;
      if (memchr(cmd, '\\n', n)) break;
    }
    cmd[n] = 0;"""
new = """    char cmd[8192];
    size_t n = 0;
    for (;;) {
      if (n + 1 >= sizeof(cmd)) break;
      char ch;
      ssize_t r = read(c, &ch, 1);
      if (r <= 0) break;
      if (ch == '\\n') break;
      cmd[n++] = ch;
    }
    cmd[n] = 0;"""
assert old in s, 'daemon read loop anchor not found'
s = s.replace(old, new, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('stage5 daemon read fixed')

# 2) magisk_mount.c: only overlay /system/bin (skip vendor/xbin to avoid breaking things)
p2 = r'D:\AI Project\NOH-AN01-Kit\probe\magisk_mount.c'
s2 = io.open(p2, encoding='utf-8').read()
old2 = '''  const char *dirs[3] = {"/system/bin", "/system/xbin", "/vendor/bin"};
  const char *tags[3] = {"bin", "xbin", "vbin"};
  for (int i = 0; i < 3; i++) {'''
new2 = '''  const char *dirs[1] = {"/system/bin"};
  const char *tags[1] = {"bin"};
  for (int i = 0; i < 1; i++) {'''
assert old2 in s2, 'dirs anchor not found'
s2 = s2.replace(old2, new2, 1)
io.open(p2, 'w', encoding='utf-8', newline='\n').write(s2)
print('magisk_mount restricted to /system/bin')
