#define _GNU_SOURCE
#include <stdio.h>
#include <sched.h>
#include <fcntl.h>
#include <unistd.h>
#include <sys/mount.h>
#include <errno.h>
#include <string.h>
int main(int argc,char**argv){
  int fd=open("/proc/1/ns/mnt",O_RDONLY);
  if(fd<0){ printf("open ns err=%s\n",strerror(errno)); return 1; }
  if(setns(fd,CLONE_NEWNS)!=0){ printf("setns err=%s\n",strerror(errno)); return 2; }
  close(fd);
  char link[128]; ssize_t n=readlink("/proc/self/ns/mnt",link,sizeof(link)-1);
  if(n>0){link[n]=0;printf("now ns=%s\n",link);}
  if(argc>2){
    if(mount(argv[1],argv[2],"tmpfs",0,"mode=755")!=0){ printf("mount err=%s\n",strerror(errno)); return 3; }
    printf("mounted %s -> %s\n",argv[1],argv[2]);
  }
  return 0;
}
