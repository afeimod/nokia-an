/* Real loopback transport and filesystem regression tests, no external service. */
#define _GNU_SOURCE
#include <assert.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include "core/network.c"
#include "core/header/fileLib.h"
static pthread_t owner;
static int stopped, callbacks;
static int32_t callbackResult;
int platformShouldStop(void) { return stopped; }
int32_t bridge_dsm_network_cb(uc_engine *uc,uint32_t addr,int32_t result,uint32_t userdata) {
    assert(pthread_equal(owner,pthread_self())); assert(addr==123 && userdata==456);
    callbacks++; callbackResult=result; return 0;
}
static uint16_t bindLoopback(int fd) {
    struct sockaddr_in address={.sin_family=AF_INET,.sin_addr.s_addr=htonl(INADDR_LOOPBACK)};
    assert(!bind(fd,(struct sockaddr *)&address,sizeof(address)));
    socklen_t size=sizeof(address); assert(!getsockname(fd,(struct sockaddr *)&address,&size));
    return ntohs(address.sin_port);
}
static int receive(int handle,char *data,int capacity) {
    for(int i=0;i<500;i++) { int n=my_recv(handle,data,capacity); if(n) return n; usleep(1000); }
    assert(!"TCP receive timed out"); return -1;
}
int main(int argc,char **argv) {
    assert(argc==2); owner=pthread_self();
    assert(my_socket(0,0)==MR_FAILED);
    assert(my_initNetwork(NULL,(void *)(uintptr_t)123,"cmnet",(void *)(uintptr_t)456)==MR_SUCCESS);
    assert(callbacks==0 && my_getHostByName(NULL,"127.0.0.1",NULL,NULL)==0x7f000001);
    assert(my_getHostByName(NULL,"localhost",NULL,NULL)==0x7f000001);
    assert(my_getHostByName(NULL,"localhost",(void *)(uintptr_t)123,(void *)(uintptr_t)456)==MR_WAITING);
    for(int i=0;i<1000 && !callbacks;i++) { mrpNetworkPoll(NULL); usleep(1000); }
    assert(callbacks==1 && callbackResult==0x7f000001);
    mrpNetworkPoll(NULL); assert(callbacks==1);
    assert(my_getHostByName(NULL,"localhost",(void *)(uintptr_t)123,(void *)(uintptr_t)456)==MR_WAITING);
    my_closeNetwork(); for(int i=0;i<100;i++) { mrpNetworkPoll(NULL); usleep(1000); }
    assert(callbacks==1 && !mrpNetworkPending());
    assert(my_getHostByName(NULL,"localhost",NULL,NULL)==MR_FAILED);
    my_initNetwork(NULL,NULL,"cmnet",NULL);
    int server=socket(AF_INET,SOCK_STREAM,0); assert(server>=0); uint16_t port=bindLoopback(server); assert(!listen(server,1));
    int guest=my_socket(0,0); assert(guest>0);
    int state=my_connect(guest,0x7f000001,port,1); assert(state==MR_WAITING || state==MR_SUCCESS);
    for(int i=0;i<500 && (state=my_getSocketState(guest))==MR_WAITING;i++) usleep(1000);
    assert(state==MR_SUCCESS); int peer=accept(server,NULL,NULL); assert(peer>=0);
    const char request[]="GET /mythroad HTTP/1.0\r\nHost: localhost\r\n\r\n";
    assert(my_send(guest,request,sizeof(request)-1)==sizeof(request)-1);
    char data[256]={0}; assert(recv(peer,data,sizeof(data),0)==sizeof(request)-1 && !strcmp(data,request));
    const char response[]="HTTP/1.0 200 OK\r\nContent-Length: 2\r\n\r\nOK";
    assert(send(peer,response,sizeof(response)-1,0)==sizeof(response)-1);
    assert(receive(guest,data,sizeof(data))==sizeof(response)-1 && !memcmp(data,response,sizeof(response)-1));
    close(peer); assert(receive(guest,data,sizeof(data))==MR_FAILED);
    assert(my_closeSocket(guest)==MR_SUCCESS && my_closeSocket(guest)==MR_FAILED);
    close(server);
    guest=my_socket(0,0); state=my_connect(guest,0x7f000001,port,0); assert(state==MR_FAILED); my_closeSocket(guest);
    server=socket(AF_INET,SOCK_DGRAM,0); port=bindLoopback(server); guest=my_socket(1,1);
    assert(my_sendto(guest,"ping",4,0x7f000001,port)==4);
    struct sockaddr_in from; socklen_t size=sizeof(from);
    assert(recvfrom(server,data,sizeof(data),0,(struct sockaddr *)&from,&size)==4 && !memcmp(data,"ping",4));
    assert(sendto(server,"pong",4,0,(struct sockaddr *)&from,size)==4);
    int32_t ip=0; uint16_t sourcePort=0; int n=0;
    for(int i=0;i<500 && !n;i++) { n=my_recvfrom(guest,data,sizeof(data),&ip,&sourcePort); if(!n) usleep(1000); }
    assert(n==4 && !memcmp(data,"pong",4) && ip==0x7f000001 && sourcePort==port);
    close(server); my_closeNetwork(); assert(my_send(guest,"x",1)==MR_FAILED);
    assert(my_getSocketState(-1)==MR_FAILED && my_recv(123,data,1)==MR_FAILED);
    assert(!mrpSetFileRoot(argv[1]));
    assert(my_getLen("C:\\MYTHROAD\\DATA\\SPRITE.DAT")==5);
    int f=my_open("mythroad/data/sprite.dat",MR_FILE_RDWR); assert(f>0 && my_write(f,"safe!",5)==5); my_close(f);
    assert(my_getLen("mythroad/DATA/../escape")==-1);
    assert(!my_open("mythroad/LINK/secret",MR_FILE_RDONLY));
    assert(my_getLen("mythroad/link/secret")==-1 && my_info("mythroad/link/secret")!=MR_IS_FILE);
    assert(!my_open("mythroad/link/new",MR_FILE_CREATE|MR_FILE_RDWR));
    f=my_opendir("MYTHROAD/data"); assert(f>0); assert(my_closedir(f)==MR_SUCCESS);
    assert(my_mkDir("mythroad/data/sprite.dat")==MR_FAILED);
    f=my_open("mythroad/Data/Save.DAT",MR_FILE_CREATE|MR_FILE_RDWR); assert(f>0); my_close(f);
    assert(my_getLen("mythroad/data/save.dat")==0); mrpCloseFiles();
    puts("PASS: real DNS, engine-thread callbacks/cancellation, TCP HTTP, refusal/EOF, UDP roundtrip, close/restart, FAT case paths and symlink/traversal confinement");
}
