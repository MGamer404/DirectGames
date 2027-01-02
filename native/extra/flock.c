// Loaded into the Xbox part. It locks a game's folder with flock(), and Android's shared storage and cards do not know
// that call on every phone ("Function not implemented"): it then says that another download is using the folder, and no
// game can be installed there. The same lock in its other form works. Where neither does, there is none; the app itself
// loads one game at a time.
#include <errno.h>
#include <fcntl.h>
#include <string.h>
#include <sys/file.h>
#include <sys/syscall.h>
#include <unistd.h>

__attribute__((visibility("default"))) int flock(int fd, int how)
{
    struct flock lock;
    int r = (int)syscall(SYS_flock, fd, how);

    if (!r || (errno != ENOSYS && errno != EOPNOTSUPP)) return r;
    memset(&lock, 0, sizeof(lock));
    lock.l_type = how & LOCK_UN ? F_UNLCK : how & LOCK_EX ? F_WRLCK : F_RDLCK;
    lock.l_whence = SEEK_SET;
    // Belongs to the open file, as flock's does, not to the program.
    r = fcntl(fd, how & LOCK_NB ? F_OFD_SETLK : F_OFD_SETLKW, &lock);
    if (!r) return 0;
    if (errno == EAGAIN || errno == EACCES) { errno = EWOULDBLOCK; return -1; }
    return errno == EINTR ? -1 : 0;
}
