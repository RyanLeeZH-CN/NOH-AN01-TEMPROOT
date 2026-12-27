#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <string.h>
#include <sys/mount.h>
#include <sys/stat.h>
#include <sys/wait.h>
#include <unistd.h>
int main(){
  mkdir("/data/local/tmp/ovt",0755);
  if(mount("tmpfs","/data/local/tmp/ovt","tmpfs",0,"size=8M,mode=755")!=0){printf("tmpfs mount err=%s\n",strerror(errno));}
  mkdir("/data/local/tmp/ovt/up",0755);
  mkdir("/data/local/tmp/ovt/work",0755);
  mkdir("/data/local/tmp/ovt/merged",0755);
  { int in=open("/data/local/tmp/nohsu",O_RDONLY), out=open("/data/local/tmp/ovt/up/su",O_WRONLY|O_CREAT|O_TRUNC,0755);
    char b[65536]; ssize_t n; while((n=read(in,b,sizeof(b)))>0) write(out,b,n); close(in); close(out); chmod("/data/local/tmp/ovt/up/su",0755); }
  int r=mount("overlay","/data/local/tmp/ovt/merged","overlay",0,"lowerdir=/system/bin,upperdir=/data/local/tmp/ovt/up,workdir=/data/local/tmp/ovt/work");
  printf("overlay mount r=%d errno=%s\n",r,strerror(errno));
  struct stat st;
  r=stat("/data/local/tmp/ovt/merged/sh",&st); printf("stat merged/sh r=%d mode=%o errno=%s\n",r, r==0?st.st_mode:0, strerror(errno));
  r=stat("/data/local/tmp/ovt/merged/su",&st); printf("stat merged/su r=%d mode=%o errno=%s\n",r, r==0?st.st_mode:0, strerror(errno));
  r=access("/data/local/tmp/ovt/merged/sh",X_OK); printf("access merged/sh X_OK r=%d errno=%s\n",r,strerror(errno));
  { int fd=open("/data/local/tmp/ovt/merged/sh",O_RDONLY); printf("open merged/sh r=%d errno=%s\n",fd,strerror(errno)); if(fd>=0){char b[4];printf("read=%zd\n",read(fd,b,4));close(fd);} }
  pid_t p=fork();
  if(p==0){ execl("/data/local/tmp/ovt/merged/sh","sh","-c","echo OVSH_OK","(char*)0"); perror("execl"); _exit(111); }
  int stt=0; waitpid(p,&stt,0); printf("exec merged/sh status=%d\n",stt);
  return 0;
}
