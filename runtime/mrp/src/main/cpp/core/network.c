/* Mythroad IPv4 socket ABI. Only the emulator thread touches guest memory.
 * Resolver workers own host-only jobs, never a uc_engine or guest callback.
 * Closing a session revokes every result; a late OS resolver completion is freed.
 * HTTP travels unchanged over TCP. Historical carrier proxies are not emulated. */
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <pthread.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include "./header/network.h"
#include "./header/posix_sockets.h"

#define SOCKET_LIMIT 64
#define DNS_LIMIT 8
#define NETWORK_TIMEOUT_MS 10000
#ifndef MSG_NOSIGNAL
#define MSG_NOSIGNAL 0
#endif

typedef struct { int id, fd, type, state; int64_t deadline; } GuestSocket;
static GuestSocket sockets[SOCKET_LIMIT];
static int socketCounter, initialized;
typedef struct DnsJob {
    struct DnsJob *next;
    char name[254];
    uint32_t callback, userdata;
    int done, cancelled, synchronous;
    int32_t result;
    int64_t deadline;
} DnsJob;
static pthread_mutex_t dnsLock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t dnsCond = PTHREAD_COND_INITIALIZER;
static DnsJob *dnsJobs;
static int dnsCount;

static int64_t networkNow(void) {
    struct timespec ts; clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}
static GuestSocket *lookup(int32_t id) {
    for (int i=0;i<SOCKET_LIMIT;i++) if (sockets[i].id==id && id>0) return &sockets[i];
    return NULL;
}
static int waitingError(void) { return errno==EAGAIN || errno==EWOULDBLOCK || errno==EINTR; }
static int connectionState(GuestSocket *s) {
    if (!s) return MR_FAILED;
    if (s->state!=MR_WAITING) return s->state;
    if (platformShouldStop() || networkNow()>=s->deadline) return s->state=MR_FAILED;
    struct pollfd p={.fd=s->fd,.events=POLLOUT};
    int ready=poll(&p,1,0);
    if (ready<0) return errno==EINTR ? MR_WAITING : (s->state=MR_FAILED);
    if (!ready) return MR_WAITING;
    int error=0; socklen_t size=sizeof(error);
    s->state=getsockopt(s->fd,SOL_SOCKET,SO_ERROR,&error,&size)==0 && !error ? MR_SUCCESS : MR_FAILED;
    return s->state;
}
int32 my_socket(int32 type, int32 protocol) {
    if (!initialized || (type!=0 && type!=1) || protocol!=type) return MR_FAILED;
    GuestSocket *s=NULL;
    for (int i=0;i<SOCKET_LIMIT;i++) if (!sockets[i].id) { s=&sockets[i]; break; }
    if (!s || socketCounter==INT32_MAX) return MR_FAILED;
    int fd=socket(AF_INET,type==0 ? SOCK_STREAM : SOCK_DGRAM,type==0 ? IPPROTO_TCP : IPPROTO_UDP);
    if (fd<0) return MR_FAILED;
    int flags=fcntl(fd,F_GETFL,0);
    if (flags<0 || fcntl(fd,F_SETFL,flags|O_NONBLOCK)<0) { close(fd); return MR_FAILED; }
    fcntl(fd,F_SETFD,FD_CLOEXEC);
    *s=(GuestSocket){.id=++socketCounter,.fd=fd,.type=type,.state=MR_FAILED};
    return s->id;
}
int32 my_connect(int32 id, int32 ip, uint16 port, int32 type) {
    GuestSocket *s=lookup(id);
    if (!s || !port || (type!=0 && type!=1)) return MR_FAILED;
    struct sockaddr_in address={.sin_family=AF_INET,.sin_port=htons(port),.sin_addr.s_addr=htonl((uint32_t)ip)};
    int r=connect(s->fd,(struct sockaddr *)&address,sizeof(address));
    if (!r || errno==EISCONN) return s->state=MR_SUCCESS;
    if (errno!=EINPROGRESS && errno!=EALREADY && errno!=EINTR) return s->state=MR_FAILED;
    s->state=MR_WAITING; s->deadline=networkNow()+NETWORK_TIMEOUT_MS;
    if (type==1) return MR_WAITING;
    while (connectionState(s)==MR_WAITING) {
        struct pollfd p={.fd=s->fd,.events=POLLOUT}; poll(&p,1,50);
    }
    return s->state;
}
int32 my_getSocketState(int32 id) { return connectionState(lookup(id)); }
int32 my_closeSocket(int32 id) {
    GuestSocket *s=lookup(id); if (!s) return MR_FAILED;
    shutdown(s->fd,SHUT_RDWR); int result=close(s->fd); memset(s,0,sizeof(*s));
    return result==0 ? MR_SUCCESS : MR_FAILED;
}
static void unlinkDns(DnsJob *job) {
    DnsJob **p=&dnsJobs;
    while (*p && *p!=job) p=&(*p)->next;
    if (*p) { *p=job->next; dnsCount--; free(job); }
}
int32 my_closeNetwork(void) {
    initialized=0;
    for (int i=0;i<SOCKET_LIMIT;i++) if (sockets[i].id) my_closeSocket(sockets[i].id);
    pthread_mutex_lock(&dnsLock);
    DnsJob *job=dnsJobs;
    while (job) {
        DnsJob *next=job->next;
        job->cancelled=1; job->callback=0;
        if (job->done && !job->synchronous) unlinkDns(job);
        job=next;
    }
    pthread_cond_broadcast(&dnsCond); pthread_mutex_unlock(&dnsLock);
    return MR_SUCCESS;
}
int32 my_initNetwork(uc_engine *uc, MR_INIT_NETWORK_CB cb, const char *mode, void *userdata) {
    /* No asynchronous platform setup: MR_SUCCESS means cb must not be called. */
    my_closeNetwork(); initialized=1; return MR_SUCCESS;
}
static void *resolveHost(void *argument) {
    DnsJob *job=argument;
    struct addrinfo hints={.ai_family=AF_INET,.ai_socktype=SOCK_STREAM}, *answer=NULL;
    int32_t result=MR_FAILED;
    if (!getaddrinfo(job->name,NULL,&hints,&answer)) {
        if (answer) result=(int32_t)ntohl(((struct sockaddr_in *)answer->ai_addr)->sin_addr.s_addr);
        freeaddrinfo(answer);
    }
    pthread_mutex_lock(&dnsLock);
    job->result=result; job->done=1;
    if (job->cancelled && !job->synchronous) unlinkDns(job);
    pthread_cond_broadcast(&dnsCond); pthread_mutex_unlock(&dnsLock);
    return NULL;
}
int32 my_getHostByName(uc_engine *uc, const char *name, MR_GET_HOST_CB cb, void *userdata) {
    if (!initialized || !name || !name[0] || strnlen(name,254)>=254) return MR_FAILED;
    struct in_addr numeric;
    if (inet_pton(AF_INET,name,&numeric)==1) return (int32_t)ntohl(numeric.s_addr);
    DnsJob *job=calloc(1,sizeof(*job)); if (!job) return MR_FAILED;
    strcpy(job->name,name); job->callback=(uint32_t)(uintptr_t)cb;
    job->userdata=(uint32_t)(uintptr_t)userdata; job->synchronous=cb==NULL;
    job->deadline=networkNow()+NETWORK_TIMEOUT_MS;
    pthread_mutex_lock(&dnsLock);
    if (dnsCount>=DNS_LIMIT) { pthread_mutex_unlock(&dnsLock); free(job); return MR_FAILED; }
    job->next=dnsJobs; dnsJobs=job; dnsCount++;
    pthread_t thread;
    pthread_attr_t attr; pthread_attr_init(&attr); pthread_attr_setdetachstate(&attr,PTHREAD_CREATE_DETACHED);
    int error=pthread_create(&thread,&attr,resolveHost,job); pthread_attr_destroy(&attr);
    if (error) { unlinkDns(job); pthread_mutex_unlock(&dnsLock); return MR_FAILED; }
    if (cb) { pthread_mutex_unlock(&dnsLock); return MR_WAITING; }
    while (!job->done && !job->cancelled && !platformShouldStop() && networkNow()<job->deadline) {
        struct timespec until; clock_gettime(CLOCK_REALTIME,&until); until.tv_nsec+=50000000;
        if (until.tv_nsec>=1000000000) { until.tv_sec++; until.tv_nsec-=1000000000; }
        pthread_cond_timedwait(&dnsCond,&dnsLock,&until);
    }
    int32_t result=job->done && !job->cancelled && !platformShouldStop() ? job->result : MR_FAILED;
    job->synchronous=0;
    if (job->done) unlinkDns(job); else job->cancelled=1;
    pthread_mutex_unlock(&dnsLock); return result;
}
int mrpNetworkPending(void) {
    int result=0; pthread_mutex_lock(&dnsLock);
    for (DnsJob *job=dnsJobs;job;job=job->next) if (!job->cancelled && !job->synchronous) result=1;
    pthread_mutex_unlock(&dnsLock); return result;
}
void mrpNetworkPoll(uc_engine *uc) {
    /* Called between guest events, never from a resolver thread or paused VM. */
    for (int i=0;i<DNS_LIMIT && !platformShouldStop();i++) {
        uint32_t callback=0,userdata=0; int32_t result=MR_FAILED;
        pthread_mutex_lock(&dnsLock);
        for (DnsJob *job=dnsJobs;job;job=job->next) {
            if (!job->cancelled && !job->synchronous && (job->done || networkNow()>=job->deadline)) {
                callback=job->callback; userdata=job->userdata;
                result=job->done ? job->result : MR_FAILED;
                job->callback=0; job->cancelled=1;
                if (job->done) unlinkDns(job);
                break;
            }
        }
        pthread_mutex_unlock(&dnsLock);
        if (!callback) break;
        bridge_dsm_network_cb(uc,callback,result,userdata);
    }
}
int32 my_send(int32 id, const char *buf, int len) {
    GuestSocket *s=lookup(id); if (!s || len<0 || (!buf && len)) return MR_FAILED;
    int state=connectionState(s); if (state!=MR_SUCCESS) return state==MR_WAITING ? 0 : MR_FAILED;
    ssize_t count=send(s->fd,buf,(size_t)len,MSG_NOSIGNAL);
    return count<0 ? (waitingError() ? 0 : MR_FAILED) : (int32_t)count;
}
int32 my_recv(int32 id, char *buf, int len) {
    GuestSocket *s=lookup(id); if (!s || len<0 || (!buf && len)) return MR_FAILED;
    if (!len) return 0;
    int state=connectionState(s); if (state!=MR_SUCCESS) return state==MR_WAITING ? 0 : MR_FAILED;
    ssize_t count=recv(s->fd,buf,(size_t)len,0);
    if (!count) { s->state=MR_FAILED; return MR_FAILED; }
    return count<0 ? (waitingError() ? 0 : MR_FAILED) : (int32_t)count;
}
int32 my_sendto(int32 id, const char *buf, int len, int32 ip, uint16 port) {
    GuestSocket *s=lookup(id); if (!s || s->type!=1 || !port || len<0 || (!buf && len)) return MR_FAILED;
    struct sockaddr_in address={.sin_family=AF_INET,.sin_port=htons(port),.sin_addr.s_addr=htonl((uint32_t)ip)};
    ssize_t count=sendto(s->fd,buf,(size_t)len,MSG_NOSIGNAL,(struct sockaddr *)&address,sizeof(address));
    return count<0 ? (waitingError() ? 0 : MR_FAILED) : (int32_t)count;
}
int32 my_recvfrom(int32 id, char *buf, int len, int32 *ip, uint16 *port) {
    GuestSocket *s=lookup(id); if (!s || s->type!=1 || len<0 || !ip || !port || (!buf && len)) return MR_FAILED;
    struct sockaddr_in address; socklen_t size=sizeof(address);
    ssize_t count=recvfrom(s->fd,buf,(size_t)len,0,(struct sockaddr *)&address,&size);
    if (count<0) return waitingError() ? 0 : MR_FAILED;
    *ip=(int32_t)ntohl(address.sin_addr.s_addr); *port=ntohs(address.sin_port); return (int32_t)count;
}
