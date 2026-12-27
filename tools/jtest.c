#include <stdio.h>
#include <stdint.h>
typedef uint32_t u32; typedef uint8_t u8;
static inline u32 rol32(u32 w, unsigned s){return (w<<(s&31))|(w>>((-s)&31));}
#define JH 0xdeadbeef
static inline u32 jhash2(const u32 *k, u32 length, u32 initval){
  u32 a,b,c; a=b=c=JH+(length<<2)+initval;
  while(length>3){a+=k[0];b+=k[1];c+=k[2];
    a-=c;a^=rol32(c,4);c+=b;b-=a;b^=rol32(a,6);a+=c;c-=b;c^=rol32(b,8);b+=a;
    a-=c;a^=rol32(c,16);c+=b;b-=a;b^=rol32(a,19);a+=c;c-=b;c^=rol32(b,4);b+=a;
    length-=3;k+=3;}
  switch(length){case 3:c+=k[2];case 2:b+=k[1];case 1:a+=k[0];
    c^=b;c-=rol32(b,14);a^=c;a-=rol32(c,11);b^=a;b-=rol32(a,25);
    c^=b;c-=rol32(b,16);a^=c;a-=rol32(c,4);b^=a;b-=rol32(a,14);c^=b;c-=rol32(b,24);
    case 0:break;}
  return c;
}
int main(){
  unsigned long long addrs[]={0x0000007d0befe0c8ULL,0x0000006d0c8660c8ULL,0x0000006d0cff90c8ULL,0x0000006d0e06d0c8ULL};
  unsigned long long mms[]={0,0xffffff8001234000ULL,0xffffff87abcdef00ULL};
  for(int m=0;m<3;m++){
    printf("mm=%llx:",mms[m]);
    for(int i=0;i<4;i++){
      u32 w[4]={mms[m]&0xffffffff, mms[m]>>32, (addrs[i]&~0xfff), ((addrs[i]&~0xfff)>>32)};
      unsigned off=addrs[i]&0xfff;
      printf(" %u", jhash2(w,4,off)&2047);
    }
    printf("\n");
  }
  return 0;
}
