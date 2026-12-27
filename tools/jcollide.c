#include <stdio.h>
#include <stdint.h>
typedef uint32_t u32;
static inline u32 rol32(u32 w, unsigned s){return (w<<(s&31))|(w>>((-s)&31));}
static inline u32 jhash2(const u32 *k, u32 length, u32 initval){
  u32 a,b,c; a=b=c=0xdeadbeef+(length<<2)+initval;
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
static inline u32 H(uint64_t mm, uint64_t addr){
  u32 w[4]={mm&0xffffffff, mm>>32, (u32)(addr&~0xfffULL), (u32)((addr&~0xfffULL)>>32)};
  return jhash2(w,4,addr&0xfff)&2047;
}
int main(){
  uint64_t a[]={0x7341bfb0c8ULL,0x63426360c8ULL,0x6343c820c8ULL,0x6343f320c8ULL,0x63444c80c8ULL,0x63449030c8ULL,0x6344a110c8ULL,0x6344ea30c8ULL};
  uint64_t mm=0xffffffdc8145bc00ULL;
  for(int i=0;i<8;i++) printf("%u ",H(mm,a[i])); printf(" <- found mm\n");
  uint64_t x=0x123456789abcdefULL; long cnt=0, cnt4=0;
  for(long it=0; it<50000000; it++){
    x ^= x<<13; x^=x>>7; x^=x<<17;
    u32 h0=H(x,a[0]); int ok=1;
    for(int i=1;i<8;i++) if(H(x,a[i])!=h0){ok=0;break;}
    if(ok) cnt++;
    int ok4=1; u32 h0b=H(x,a[0]);
    for(int i=1;i<4;i++) if(H(x,a[i])!=h0b){ok4=0;break;}
    if(ok4) cnt4++;
  }
  printf("50M random: all8=%ld first4=%ld\n",cnt,cnt4);
  return 0;
}
