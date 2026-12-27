// sysscan.c — 遍历 /sys（可加别的根），找可读小文件里出现 "fffff..." 样式字符串的节点
#define _GNU_SOURCE
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <dirent.h>
#include <sys/stat.h>
#include <fcntl.h>
#include <unistd.h>

static long nfiles = 0, nread = 0, nhit = 0;

static void scan_file(const char *path){
    struct stat st;
    if (stat(path, &st) != 0) return;
    if (!S_ISREG(st.st_mode)) return;
    if (st.st_size == 0 || st.st_size > 65536) return;
    int fd = open(path, O_RDONLY|O_NONBLOCK);
    if (fd < 0) return;
    char buf[8192];
    ssize_t n = read(fd, buf, sizeof(buf)-1);
    close(fd);
    if (n <= 0) return;
    buf[n] = 0;
    nread++;
    /* 找 fffff 开头的十六进制串 */
    char *p = buf, *hit = NULL;
    while ((p = memmem(p, n - (p - buf), "fffff", 5)) != NULL) {
        int len = 0;
        while (p[len] && ((p[len]>='0'&&p[len]<='9')||(p[len]>='a'&&p[len]<='f'))) len++;
        if (len >= 10) { hit = p; break; }
        p += 1;
    }
    if (hit){
        nhit++;
        char snip[80]; int l=0;
        while (l<60 && hit[l] && hit[l] != '\n' && hit[l] != ' ') { snip[l]=hit[l]; l++; }
        snip[l]=0;
        printf("HIT %s => %s\n", path, snip);
    }
}

static void walk(const char *dir, int depth){
    if (depth > 10 || nfiles > 400000) return;
    DIR *d = opendir(dir);
    if (!d) return;
    struct dirent *e;
    char path[512];
    while ((e = readdir(d)) != NULL){
        if (!strcmp(e->d_name,".") || !strcmp(e->d_name,"..")) continue;
        snprintf(path, sizeof path, "%s/%s", dir, e->d_name);
        struct stat st;
        if (lstat(path, &st) != 0) continue;
        if (S_ISDIR(st.st_mode)) walk(path, depth+1);
        else if (S_ISREG(st.st_mode)) { nfiles++; scan_file(path); }
    }
    closedir(d);
}

int main(int argc, char **argv){
    const char *roots[] = {"/sys", "/proc", "/dev", NULL};
    if (argc > 1) { walk(argv[1], 0); }
    else { for (int i=0; roots[i]; i++) walk(roots[i], 0); }
    printf("--- done: files=%ld read=%ld hits=%ld ---\n", nfiles, nread, nhit);
    return 0;
}
