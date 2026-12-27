#define _GNU_SOURCE
#include <stdio.h>
#include <stdint.h>
#include <errno.h>
#include <string.h>
#include <unistd.h>
#include <fcntl.h>
#include <sys/syscall.h>
#include <linux/bpf.h>

int main(){
    char buf[4096];
    errno=0;
    long n = syscall(SYS_syslog, 3 /*SYSLOG_ACTION_READ_ALL*/, buf, sizeof(buf)-1);
    printf("syslog(READ_ALL) = %ld errno=%d (%s)\n", n, errno, strerror(errno));
    if(n>0){ buf[n]=0; printf("  head: %.200s\n", buf); }
    errno=0;
    long sz = syscall(SYS_syslog, 10 /*SIZE_BUFFER*/, NULL, 0);
    printf("syslog(SIZE_BUFFER) = %ld errno=%d (%s)\n", sz, errno, strerror(errno));
    errno=0;
    int fd=open("/dev/kmsg", O_RDONLY|O_NONBLOCK);
    printf("open(/dev/kmsg) = %d errno=%d (%s)\n", fd, errno, strerror(errno));
    if(fd>=0) close(fd);

    /* bpf */
    union bpf_attr attr; memset(&attr,0,sizeof attr);
    attr.map_type = BPF_MAP_TYPE_ARRAY; attr.key_size=4; attr.value_size=8; attr.max_entries=1;
    errno=0;
    int mfd = syscall(SYS_bpf, BPF_MAP_CREATE, &attr, sizeof(attr));
    printf("bpf(MAP_CREATE) = %d errno=%d (%s)\n", mfd, errno, strerror(errno));
    if(mfd>=0) close(mfd);
    return 0;
}
