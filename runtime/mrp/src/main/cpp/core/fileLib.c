#include "./header/fileLib.h"
#include "./header/utils.h"

#include <string.h>
#include <dirent.h>
#include <fcntl.h>
#include <limits.h>
#include <malloc.h>
#include <sys/stat.h>
#include <strings.h>
#include <zlib.h>

// mrc_open需要返回0表示失败
static struct rb_root filef_map = RB_ROOT;
static uint32_t filef_count = 0;

// mrc_findStart需要返回-1表示失败
static struct rb_root dirf_map = RB_ROOT;
static uint32_t dirf_count = 0;

/* One engine-owned filesystem root; never changes the process CWD. */
static char mrp_root[PATH_MAX];
int mrpSetFileRoot(const char *root) {
    char canonical[PATH_MAX];
    if (!root || !realpath(root, canonical)) return -1;
    snprintf(mrp_root, sizeof(mrp_root), "%s", canonical);
    return 0;
}
static int scoped_path(const char *path, char *out) {
    if (!path || !mrp_root[0]) return -1;
    size_t rootlen = strlen(mrp_root);
    if (!strncmp(path, mrp_root, rootlen) && (path[rootlen]=='/' || !path[rootlen])) path += rootlen;
    if (path[0] && path[1]==':') path += 2;
    while (*path=='/' || *path=='\\') path++;
    size_t used=rootlen;
    memcpy(out,mrp_root,used+1);
    while (*path) {
        const char *end=path;
        while (*end && *end!='/' && *end!='\\') end++;
        size_t length=(size_t)(end-path);
        if (length==2 && path[0]=='.' && path[1]=='.') return -1;
        if (length && !(length==1 && path[0]=='.')) {
            if (length>NAME_MAX || used+length+2>=PATH_MAX) return -1;
            char component[NAME_MAX+1]; memcpy(component,path,length); component[length]=0;
            /* Resolve within the already-confined parent, for reads AND writes.
             * This preserves legacy FAT case semantics without opening a second
             * unchecked path through a differently-cased symlink. */
            DIR *parent=opendir(out);
            if (parent) {
                struct dirent *entry;
                char folded[NAME_MAX+1]={0};
                while ((entry=readdir(parent))) {
                    if (!strcmp(entry->d_name,component)) { folded[0]=0; break; }
                    if (!folded[0] && !strcasecmp(entry->d_name,component))
                        snprintf(folded,sizeof(folded),"%s",entry->d_name);
                }
                if (folded[0]) snprintf(component,sizeof(component),"%s",folded);
                closedir(parent);
            }
            length=strlen(component);
            out[used++]='/'; memcpy(out+used,component,length); used+=length; out[used]=0;
            struct stat st;
            if (!lstat(out,&st) && S_ISLNK(st.st_mode)) return -1;
        }
        path=end; while (*path=='/' || *path=='\\') path++;
    }
    /* Reject symlinks escaping the root, including parents of new files. */
    char ancestor[PATH_MAX], actual[PATH_MAX];
    snprintf(ancestor,sizeof(ancestor),"%s",out);
    while (!realpath(ancestor,actual)) {
        char *slash=strrchr(ancestor,'/');
        if (!slash || slash<=ancestor+(int)rootlen) { snprintf(actual,sizeof(actual),"%s",mrp_root); break; }
        *slash=0;
    }
    return strncmp(actual,mrp_root,rootlen) || (actual[rootlen] && actual[rootlen]!='/') ? -1 : 0;
}
void mrpCloseFiles(void) {
    struct rb_node *node;
    while ((node=rb_first(&filef_map))) {
        uIntMap *entry=rb_entry(node,uIntMap,node);
        close((int)(intptr_t)entry->data); rb_erase(node,&filef_map); free(entry);
    }
    while ((node=rb_first(&dirf_map))) {
        uIntMap *entry=rb_entry(node,uIntMap,node);
        closedir((DIR *)entry->data); rb_erase(node,&dirf_map); free(entry);
    }
    filef_count=dirf_count=0;
}

/* MRP assets are commonly authored on case-insensitive filesystems. */
static int resolve_case_insensitive(const char *path, char *resolved, size_t capacity) {
    if (path == NULL || resolved == NULL || capacity == 0 || path[0] == '\0') {
        return -1;
    }

    size_t used = 0;
    if (path[0] == '/') {
        if (capacity < 2) return -1;
        resolved[used++] = '/';
        resolved[used] = '\0';
    } else {
        if (capacity < 2) return -1;
        resolved[used++] = '.';
        resolved[used] = '\0';
    }

    const char *part = path;
    while (*part != '\0') {
        while (*part == '/') part++;
        if (*part == '\0') break;
        const char *end = part;
        while (*end != '\0' && *end != '/') end++;
        size_t part_len = (size_t)(end - part);
        if ((part_len == 1 && part[0] == '.') || part_len == 0) {
            part = end;
            continue;
        }

        char component[NAME_MAX + 1];
        if (part_len > NAME_MAX) return -1;
        memcpy(component, part, part_len);
        component[part_len] = '\0';

        const char *match = component;
        if (strcmp(component, "..") != 0) {
            DIR *dir = opendir(resolved);
            if (dir == NULL) return -1;
            struct dirent *entry;
            match = NULL;
            while ((entry = readdir(dir)) != NULL) {
                if (strcasecmp(entry->d_name, component) == 0) {
                    match = entry->d_name;
                    break;
                }
            }
            if (match == NULL) {
                closedir(dir);
                return -1;
            }
            char next[NAME_MAX + 1];
            memcpy(next, match, strlen(match) + 1);
            closedir(dir);
            memcpy(component, next, strlen(next) + 1);
            match = component;
        }

        size_t component_len = strlen(match);
        size_t separator = used > 0 && resolved[used - 1] != '/' ? 1 : 0;
        if (used + separator + component_len + 1 > capacity) return -1;
        if (separator) resolved[used++] = '/';
        memcpy(resolved + used, match, component_len);
        used += component_len;
        resolved[used] = '\0';
        part = end;
    }
    return 0;
}

static const char *existing_path(const char *path, char *resolved, size_t capacity) {
    /* scoped_path already resolves case and rejects every symlink component. */
    return path;
}

int32_t my_open(const char *filename, uint32_t mode) {
    int f;
    int new_mode = 0;

    if (mode & MR_FILE_RDONLY) new_mode = O_RDONLY;
    if (mode & MR_FILE_WRONLY) new_mode = O_WRONLY;
    if (mode & MR_FILE_RDWR) new_mode = O_RDWR;
    if (mode & MR_FILE_CREATE) new_mode |= O_CREAT;

#ifdef _WIN32
    new_mode |= O_RAW;
#endif

    char scoped[PATH_MAX], resolved[PATH_MAX];
    if (scoped_path(filename, scoped)) return 0;
    filename = scoped;
    const char *open_path = filename;
    if (!(mode & (MR_FILE_CREATE | MR_FILE_WRONLY | MR_FILE_RDWR))) {
        open_path = existing_path(filename, resolved, sizeof(resolved));
    }
    f = open((char *)open_path, new_mode, S_IRWXU | S_IRWXG | S_IRWXO);
    if (f == -1) {
        return 0;
    }

    filef_count++;
    uIntMap *obj = malloc(sizeof(uIntMap));
    obj->key = filef_count;
    obj->data = (void *)(intptr_t)f;
    uIntMap_insert(&filef_map, obj);
    return filef_count;
}

int32_t my_close(int32_t f) {
    uIntMap *obj = uIntMap_delete(&filef_map, f);
    if (obj == NULL) {
        return MR_FAILED;
    }
    if (f == filef_count) {
        filef_count--;
    }
    int fh = (int)(intptr_t)obj->data;
    free(obj);
    if (close(fh) != 0) {
        return MR_FAILED;
    }
    return MR_SUCCESS;
}

int32_t my_seek(int32_t f, int32_t pos, int method) {
    uIntMap *obj = uIntMap_search(&filef_map, f);
    if (obj == NULL) {
        return MR_FAILED;
    }
    off_t ret = lseek((int)(intptr_t)obj->data, (off_t)pos, method);
    if (ret == -1) {
        return MR_FAILED;
    }
    return MR_SUCCESS;
}

int32_t my_read(int32_t f, void *p, uint32_t l) {
    uIntMap *obj = uIntMap_search(&filef_map, f);
    if (obj == NULL) {
        return MR_FAILED;
    }
    int32_t readnum = read((int)(intptr_t)obj->data, p, (size_t)l);
    if (readnum == -1) {
        return MR_FAILED;
    }
    return readnum;
}

int32_t my_write(int32_t f, void *p, uint32_t l) {
    uIntMap *obj = uIntMap_search(&filef_map, f);
    if (obj == NULL) {
        return MR_FAILED;
    }
    int32_t writenum = write((int)(intptr_t)obj->data, p, (size_t)l);
    if (writenum == -1) {
        return MR_FAILED;
    }
    return writenum;
}

int32_t my_rename(const char *oldname, const char *newname) {
    char oldpath[PATH_MAX], newpath[PATH_MAX];
    if (scoped_path(oldname,oldpath) || scoped_path(newname,newpath)) return MR_FAILED;
    int ret = rename(oldpath, newpath);
    if (ret != 0) {
        return MR_FAILED;
    }
    return MR_SUCCESS;
}

int32_t my_remove(const char *filename) {
    char path[PATH_MAX]; if (scoped_path(filename,path)) return MR_FAILED;
    int ret = remove(path);
    if (ret != 0) {
        return MR_FAILED;
    }
    return MR_SUCCESS;
}

int32_t my_getLen(const char *filename) {
    struct stat s1;
    char scoped[PATH_MAX]; if (scoped_path(filename,scoped)) return -1;
    filename=scoped;
    char resolved[PATH_MAX];
    int ret = stat(existing_path(filename, resolved, sizeof(resolved)), &s1);
    if (ret != 0)
        return -1;
    return s1.st_size;
}

int32_t my_mkDir(const char *name) {
    char path[PATH_MAX]; if (scoped_path(name,path)) return MR_FAILED; name=path;
    int ret;
    struct stat existing;
    if (stat(name, &existing) == 0) {
        return S_ISDIR(existing.st_mode) ? MR_SUCCESS : MR_FAILED;
    }
#ifndef _WIN32
    ret = mkdir(name, S_IRWXU | S_IRWXG | S_IRWXO);
#else
    ret = mkdir(name);
#endif
    if (ret != 0) {
        return MR_FAILED;
    }
ok:
    return MR_SUCCESS;
}

int32_t my_rmDir(const char *name) {
    char path[PATH_MAX]; if (scoped_path(name,path)) return MR_FAILED;
    int ret = rmdir(path);
    if (ret != 0) {
        return MR_FAILED;
    }
    return MR_SUCCESS;
}

int32_t my_info(const char *filename) {
    struct stat s1;
    char scoped[PATH_MAX]; if (scoped_path(filename,scoped)) return -1;
    filename=scoped;
    char resolved[PATH_MAX];
    int ret = stat(existing_path(filename, resolved, sizeof(resolved)), &s1);

    if (ret != 0) {
        return MR_IS_INVALID;
    }
    if (s1.st_mode & S_IFDIR) {
        return MR_IS_DIR;
    } else if (s1.st_mode & S_IFREG) {
        return MR_IS_FILE;
    }
    return MR_IS_INVALID;
}

int32_t my_opendir(const char *name) {
    char path[PATH_MAX]; if (scoped_path(name,path)) return MR_FAILED;
    DIR *pDir = opendir(path);
    if (pDir != NULL) {
        dirf_count++;
        uIntMap *obj = malloc(sizeof(uIntMap));
        obj->key = dirf_count;
        obj->data = (void *)pDir;
        uIntMap_insert(&dirf_map, obj);
        return dirf_count;
    }
    return MR_FAILED;
}

char *my_readdir(int32_t f) {
    uIntMap *obj = uIntMap_search(&dirf_map, f);
    if (obj == NULL) {
        return NULL;
    }
    struct dirent *pDt = readdir((DIR *)obj->data); // 手册说返回的内存可能是静态分配的，不要尝试free()
    if (pDt != NULL) {
        return pDt->d_name;
    }
    return NULL;
}

int32_t my_closedir(int32_t f) {
    uIntMap *obj = uIntMap_delete(&dirf_map, f);
    if (obj == NULL) {
        return MR_FAILED;
    }
    if (f == dirf_count) {
        dirf_count--;
    }
    DIR *pDir = (DIR *)obj->data;
    free(obj);
    if (closedir(pDir) != 0) {
        return MR_FAILED;
    }
    return MR_SUCCESS;
}

void writeFile(const char *filename, void *data, uint32 length) {
    int fh = my_open(filename, MR_FILE_CREATE | MR_FILE_RDWR);
    int32_t wLen = 0;
    char *ptr = (char *)data;
    do {
        ptr += wLen;
        wLen = my_write(fh, ptr, length < 1000 ? length : 1000);
        if (wLen == MR_FAILED) {
            break;
        }
        length -= wLen;
    } while (length > 0);
    my_close(fh);
}

char *readFile(const char *filename) {
    int32_t len=my_getLen(filename);
    if (len<=0 || len>64*1024*1024) return NULL;
    char *buffer=malloc((size_t)len);
    if (!buffer) return NULL;
    int32_t handle=my_open(filename,MR_FILE_RDONLY);
    if (!handle) { free(buffer); return NULL; }
    int32_t offset=0;
    while (offset<len) {
        int32_t count=my_read(handle,buffer+offset,(uint32_t)(len-offset));
        if (count<=0) { my_close(handle); free(buffer); return NULL; }
        offset+=count;
    }
    my_close(handle); return buffer;
}
