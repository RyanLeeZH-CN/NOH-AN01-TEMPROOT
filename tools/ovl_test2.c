#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <sched.h>
#include <stdio.h>
#include <string.h>
#include <sys/mount.h>
#include <sys/stat.h>
#include <sys/wait.h>
#include <unistd.h>
int main(int argc,char**argv){
  int keep = (argc>1 && strcmp(argv[1],"--keep")==0);
  int fd=open("/proc/1/ns/mnt",O_RDONLY);
  if(fd>=0){ if(setns(fd,CLONE_NEWNS)!=0) printf("setns err=%s\n",strerror(errno)); close(fd); }
  mkdir("/data/local/tmp/ovt2",0755);
  mount("tmpfs","/data/local/tmp/ovt2","tmpfs",0,"size=8M,mode=755");
  mkdir("/data/local/tmp/ovt2/up",0755); mkdir("/data/local/tmp/ovt2/work",0755);
  { int in=open("/data/local/tmp/nohsu",O_RDONLY), out=open("/data/local/tmp/ovt2/up/su",O_WRONLY|O_CREAT|O_TRUNC,0755);
    char b[65536]; ssize_t n; while((n=read(in,b,sizeof(b)))>0) write(out,b,n); close(in); close(out); chmod("/data/local/tmp/ovt2/up/su",0755); }
  int r=mount("overlay","/system/bin","overlay",0,"lowerdir=/system/bin,upperdir=/data/local/tmp/ovt2/up,workdir=/data/local/tmp/ovt2/work");
  printf("mount overlay on /system/bin r=%d err=%s\n",r,strerror(errno));
  struct stat st;
  printf("stat /system/bin/su => %d mode=%o err=%s\n", stat("/system/bin/su",&st), stat("/system/bin/su",&st)==0?st.st_mode:0, strerror(errno));
  printf("access /system/bin/sh X_OK => %d err=%s\n", access("/system/bin/sh",X_OK), strerror(errno));
  pid_t p=fork();
  if(p==0){ execl("/system/bin/sh","sh","-c","echo OV_SYSTEM_SH_OK","(char*)0"); printf("execl err=%s\n",strerror(errno)); _exit(111); }
  int stt=0; waitpid(p,&stt,0); printf("child exec /system/bin/sh status=%d\n",stt);
  if(!keep){ int u=mount(NULL,"/system/bin",NULL,MNT_DETACH,NULL); printf("umount2(/system/bin) r=%d err=%s\n",u,strerror(errno)); }
  return 0;
}
