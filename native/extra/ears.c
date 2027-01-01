// A game's sound for a television. Android hands it out only after a question at each start, so it is taken where
// the game gives it to Android: every sound driver here (Wine's, its helper for Linux, the retro player, the Mac
// engine) leaves a function with AAudio that fills its buffer. This library is asked first, puts its own function
// in between, and copies what comes by into a ring in a file shared with the app, while the app listens.
// Wine's programs load it through LD_PRELOAD; into the Mac engine it is set by hand ([into]).
// Nobody listens: one comparison for each buffer.
#include "ears.h"
#include <aaudio/AAudio.h>
#include <android/log.h>
#include <dlfcn.h>
#include <elf.h>
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <link.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <time.h>
#include <unistd.h>

#define OPEN __attribute__((visibility("default")))

static _Atomic(struct ears *) ours;

static int64_t now_ms(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return (int64_t)t.tv_sec * 1000 + t.tv_nsec / 1000000; }

static struct ears *map(const char *path) {
    struct ears *e = NULL;
    const int f = open(path, O_RDWR | O_CREAT | O_CLOEXEC, 0600);
    if (f < 0) return NULL;
    if (!ftruncate(f, sizeof(struct ears))) {
        e = mmap(NULL, sizeof(struct ears), PROT_READ | PROT_WRITE, MAP_SHARED, f, 0);
        if (e == MAP_FAILED) e = NULL;
    }
    close(f);
    if (e) atomic_store(&e->mark, EARS_MARK);
    return e;
}

static int heard(struct ears *e) {
    if (!atomic_load_explicit(&e->hear, memory_order_relaxed)) return 0;
    const int64_t d = now_ms() - atomic_load_explicit(&e->beat, memory_order_relaxed);
    return d > -1000 && d < 1000;
}

// ---- the game's side

struct tap {
    AAudioStream_dataCallback next;
    void *user;
    AAudioStream *stream;
    int out, format, channels;
    uint32_t rate, id;
    int slot;
};

static _Atomic uint32_t count;

static int claim(struct ears *e, struct tap *t) {
    const int64_t n = now_ms();
    for (int i = 0; i < EARS_SLOTS; i++) {
        struct ears_slot *s = &e->slot[i];
        uint32_t was = atomic_load(&s->owner);
        const int64_t d = n - atomic_load(&s->last);
        if (was == t->id) return i;
        if (was && d > -2000 && d < 2000) continue;
        atomic_store(&s->last, n);
        if (!atomic_compare_exchange_strong(&s->owner, &was, t->id)) continue;
        s->rate = t->rate;
        return i;
    }
    return -1;
}

static inline int16_t cut(float v) { return (int16_t)(v > 32767.f ? 32767.f : v < -32768.f ? -32768.f : v); }

static void copy(struct ears *e, struct tap *t, const void *data, int32_t n) {
    if (t->channels < 1 || n <= 0) return;
    struct ears_slot *s = t->slot >= 0 ? &e->slot[t->slot] : NULL;
    if (!s || atomic_load_explicit(&s->owner, memory_order_relaxed) != t->id) {
        if ((t->slot = claim(e, t)) < 0) return;
        s = &e->slot[t->slot];
    }
    const int c = t->channels;
    uint32_t w = atomic_load_explicit(&s->wrote, memory_order_relaxed);
#define TAKE(TYPE, FACTOR) do { \
        const TYPE *d = (const TYPE *)data; \
        for (int32_t i = 0; i < n; i++, d += c) { \
            float l = d[0] * (FACTOR), r = c > 1 ? d[1] * (FACTOR) : l; \
            if (c >= 4) { /* front, middle, bass, then what is behind */ \
                const float m = c >= 6 ? d[2] * (FACTOR) * 0.707f : 0; \
                for (int k = c >= 6 ? 4 : 2; k + 1 < c; k += 2) { l += d[k] * (FACTOR) * 0.707f; r += d[k + 1] * (FACTOR) * 0.707f; } \
                l += m; r += m; \
            } \
            int16_t *to = &s->ring[((w + (uint32_t)i) % EARS_FRAMES) * 2]; \
            to[0] = cut(l); to[1] = cut(r); \
        } } while (0)
    switch (t->format) {
        case AAUDIO_FORMAT_PCM_I16: TAKE(int16_t, 1.f); break;
        case AAUDIO_FORMAT_PCM_FLOAT: TAKE(float, 32767.f); break;
        case 4 /* 32 bits, from Android 12 */: TAKE(int32_t, 1.f / 65536.f); break;
        default: return;
    }
#undef TAKE
    atomic_store_explicit(&s->wrote, w + (uint32_t)n, memory_order_release);
    atomic_store_explicit(&s->last, now_ms(), memory_order_relaxed);
}

static size_t width(int format) { return format == AAUDIO_FORMAT_PCM_I16 ? 2 : format == 3 ? 3 : 4; }

static aaudio_data_callback_result_t give(AAudioStream *stream, void *me, void *data, int32_t n) {
    struct tap *t = me;
    const aaudio_data_callback_result_t r = t->next(stream, t->user, data, n);
    struct ears *e = atomic_load_explicit(&ours, memory_order_relaxed);
    if (!e || !heard(e)) return r;
    if (t->stream != stream) {
        t->out = AAudioStream_getDirection(stream) == AAUDIO_DIRECTION_OUTPUT;
        t->format = AAudioStream_getFormat(stream);
        t->channels = AAudioStream_getChannelCount(stream);
        t->rate = (uint32_t)AAudioStream_getSampleRate(stream);
        t->stream = stream;
        if (t->slot >= 0) { atomic_store(&e->slot[t->slot].owner, 0); t->slot = -1; }
    }
    if (!t->out) return r;
    copy(e, t, data, n);
    if (atomic_load_explicit(&e->quiet, memory_order_relaxed)) memset(data, 0, (size_t)n * (size_t)t->channels * width(t->format));
    return r;
}

typedef void (*set_t)(AAudioStreamBuilder *, AAudioStream_dataCallback, void *);

/** Stands in front of Android's function of this name. */
OPEN void AAudioStreamBuilder_setDataCallback(AAudioStreamBuilder *b, AAudioStream_dataCallback f, void *user) {
    static set_t real;
    if (!real) { void *l = dlopen("libaaudio.so", RTLD_NOW); real = l ? (set_t)dlsym(l, "AAudioStreamBuilder_setDataCallback") : NULL; }
    if (!real) return;
    if (!atomic_load(&ours)) { const char *p = getenv("DG_EARS"); if (p && *p) atomic_store(&ours, map(p)); }
    // A few bytes for each stream a game opens. They stay: nobody tells when Android has asked for the last time.
    struct tap *t = f && atomic_load(&ours) ? calloc(1, sizeof(*t)) : NULL;
    if (!t) { real(b, f, user); return; }
    t->next = f; t->user = user; t->slot = -1;
    t->id = ((uint32_t)getpid() << 10 | (atomic_fetch_add(&count, 1) & 1023)) | 1u << 31;
    real(b, give, t);
}

// ---- the app's side

struct reader { struct ears *e; int main; struct { uint32_t owner, at; double part; int going; } s[EARS_SLOTS]; };

static uint32_t need(const struct ears_slot *s, double part, int n) { return (uint32_t)(part + n * (s->rate / 48000.0)) + 2; }

static void add(struct reader *r, int i, int32_t *sum, int n) {
    struct ears_slot *s = &r->e->slot[i];
    const double step = s->rate / 48000.0;
    double p = r->s[i].part;
    for (int k = 0; k < n; k++) {
        const uint32_t a = r->s[i].at + (uint32_t)p;
        const float f = (float)(p - (uint32_t)p);
        const int16_t *x = &s->ring[(a % EARS_FRAMES) * 2], *y = &s->ring[((a + 1) % EARS_FRAMES) * 2];
        sum[k * 2] += (int32_t)(x[0] + (y[0] - x[0]) * f);
        sum[k * 2 + 1] += (int32_t)(x[1] + (y[1] - x[1]) * f);
        p += step;
    }
    r->s[i].at += (uint32_t)p;
    r->s[i].part = p - (uint32_t)p;
}

#define READER(n) OPEN JNIEXPORT n

READER(jlong) JNICALL Java_com_directgames_beam_Tap_open(JNIEnv *env, jclass c, jstring path) {
    (void)c;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    struct ears *e = p ? map(p) : NULL;
    if (p) (*env)->ReleaseStringUTFChars(env, path, p);
    if (!e) return 0;
    struct reader *r = calloc(1, sizeof(*r));
    if (!r) { munmap(e, sizeof(*e)); return 0; }
    r->e = e; r->main = -1;
    atomic_store(&e->beat, now_ms());
    atomic_store(&e->hear, 1);
    return (jlong)(intptr_t)r;
}

/** Waits at most 50 ms for [n] pairs at 48000; how many came. Several sounds of a game are put together. */
READER(jint) JNICALL Java_com_directgames_beam_Tap_read(JNIEnv *env, jclass c, jlong h, jshortArray to, jint n) {
    (void)c;
    struct reader *r = (struct reader *)(intptr_t)h;
    int32_t sum[960];
    int16_t out[960];
    if (n > 480) n = 480;
    for (int round = 0; round < 50; round++) {
        const int64_t t = now_ms();
        atomic_store(&r->e->beat, t);
        int live[EARS_SLOTS], first = -1;
        for (int i = 0; i < EARS_SLOTS; i++) {
            struct ears_slot *s = &r->e->slot[i];
            const uint32_t owner = atomic_load(&s->owner);
            const int64_t d = t - atomic_load(&s->last);
            live[i] = owner && d > -200 && d < 200 && s->rate >= 4000 && s->rate <= 384000;
            if (!live[i]) { r->s[i].owner = 0; continue; }
            const uint32_t w = atomic_load_explicit(&s->wrote, memory_order_acquire);
            if (r->s[i].owner != owner) { r->s[i].owner = owner; r->s[i].at = w; r->s[i].part = 0; r->s[i].going = 0; }
            // Too much waits, as after a hold-up here: the oldest goes.
            if (w - r->s[i].at > s->rate / 12) r->s[i].at = w - need(s, 0, n) - s->rate / 100;
            if (first < 0) first = i;
        }
        // One of them sets the pace: they all follow the phone's own clock.
        if (r->main < 0 || !live[r->main]) r->main = first;
        const int m = r->main;
        if (m >= 0 && atomic_load_explicit(&r->e->slot[m].wrote, memory_order_acquire) - r->s[m].at >= need(&r->e->slot[m], r->s[m].part, n)) {
            memset(sum, 0, sizeof(sum));
            for (int i = 0; i < EARS_SLOTS; i++) {
                if (!live[i]) continue;
                struct ears_slot *s = &r->e->slot[i];
                const uint32_t has = atomic_load_explicit(&s->wrote, memory_order_acquire) - r->s[i].at, want = need(s, r->s[i].part, n);
                // The others keep ten milliseconds ready, since they come at other moments.
                if (i != m) { if (!r->s[i].going) { if (has < want + s->rate / 100) continue; r->s[i].going = 1; } else if (has < want) { r->s[i].going = 0; continue; } }
                add(r, i, sum, n);
            }
            for (int k = 0; k < n * 2; k++) out[k] = (int16_t)(sum[k] > 32767 ? 32767 : sum[k] < -32768 ? -32768 : sum[k]);
            (*env)->SetShortArrayRegion(env, to, 0, n * 2, out);
            return n;
        }
        const struct timespec one = {0, 1000000};
        nanosleep(&one, NULL);
    }
    return 0;
}

/** The phone itself stays silent. */
READER(void) JNICALL Java_com_directgames_beam_Tap_quiet(JNIEnv *env, jclass c, jlong h, jboolean on) { (void)env; (void)c; atomic_store(&((struct reader *)(intptr_t)h)->e->quiet, on ? 1 : 0); }

READER(void) JNICALL Java_com_directgames_beam_Tap_close(JNIEnv *env, jclass c, jlong h) {
    (void)env; (void)c;
    struct reader *r = (struct reader *)(intptr_t)h;
    atomic_store(&r->e->hear, 0);
    atomic_store(&r->e->quiet, 0);
    munmap(r->e, sizeof(*r->e));
    free(r);
}

/** For players inside the app: where they put their sound. Before they open it. */
READER(void) JNICALL Java_com_directgames_beam_Tap_here(JNIEnv *env, jclass c, jstring path) {
    (void)c;
    if (atomic_load(&ours)) return;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    if (p) { atomic_store(&ours, map(p)); (*env)->ReleaseStringUTFChars(env, path, p); }
}

/** For sound that Java code plays (a stream): [n] samples of [bytes], 16 bits each. */
READER(void) JNICALL Java_com_directgames_beam_Tap_put(JNIEnv *env, jclass c, jbyteArray bytes, jint n, jint rate, jint channels) {
    static struct tap t = {.slot = -1, .format = AAUDIO_FORMAT_PCM_I16};
    (void)c;
    struct ears *e = atomic_load(&ours);
    if (!e || !heard(e) || channels < 1 || n <= 0 || n > (*env)->GetArrayLength(env, bytes) / 2) return;
    if (!t.id) t.id = ((uint32_t)getpid() << 10 | 1023) | 1u << 31;
    if (t.rate != (uint32_t)rate && t.slot >= 0) { atomic_store(&e->slot[t.slot].owner, 0); t.slot = -1; }
    t.rate = (uint32_t)rate; t.channels = channels;
    jbyte *b = (*env)->GetByteArrayElements(env, bytes, NULL);
    if (b) { copy(e, &t, b, n / channels); (*env)->ReleaseByteArrayElements(env, bytes, b, JNI_ABORT); }
}

// ---- into a library that is loaded already

struct look { const char *name; int done; };

static int lead(struct dl_phdr_info *i, size_t size, void *arg) {
    struct look *l = arg;
    (void)size;
    const char *base = i->dlpi_name ? strrchr(i->dlpi_name, '/') : NULL;
    if (strcmp(base ? base + 1 : i->dlpi_name ? i->dlpi_name : "", l->name)) return 0;
    const ElfW(Dyn) *d = NULL;
    for (int k = 0; k < i->dlpi_phnum; k++) if (i->dlpi_phdr[k].p_type == PT_DYNAMIC) d = (const void *)(i->dlpi_addr + i->dlpi_phdr[k].p_vaddr);
    const ElfW(Sym) *symbols = NULL; const char *names = NULL; const ElfW(Rela) *table = NULL; size_t n = 0;
    for (; d && d->d_tag != DT_NULL; d++) {
        if (d->d_tag == DT_SYMTAB) symbols = (const void *)(i->dlpi_addr + d->d_un.d_ptr);
        if (d->d_tag == DT_STRTAB) names = (const void *)(i->dlpi_addr + d->d_un.d_ptr);
        if (d->d_tag == DT_JMPREL) table = (const void *)(i->dlpi_addr + d->d_un.d_ptr);
        if (d->d_tag == DT_PLTRELSZ) n = d->d_un.d_val / sizeof(ElfW(Rela));
    }
    if (!symbols || !names || !table) return 1;
    for (size_t k = 0; k < n; k++) {
        if (strcmp(names + symbols[ELF64_R_SYM(table[k].r_info)].st_name, "AAudioStreamBuilder_setDataCallback")) continue;
        void **at = (void **)(i->dlpi_addr + table[k].r_offset);
        const uintptr_t page = (uintptr_t)sysconf(_SC_PAGESIZE), start = (uintptr_t)at & ~(page - 1);
        if (mprotect((void *)start, page, PROT_READ | PROT_WRITE)) return 1;
        *at = (void *)AAudioStreamBuilder_setDataCallback;
        // Android locks these pages after loading; the page may hold others that are still written to, so it stays open
        // only where it was so.
        for (int q = 0; q < i->dlpi_phnum; q++) {
            const ElfW(Phdr) *p = &i->dlpi_phdr[q];
            if (p->p_type == PT_GNU_RELRO && start >= ((i->dlpi_addr + p->p_vaddr) & ~(page - 1)) && start + page <= ((i->dlpi_addr + p->p_vaddr + p->p_memsz + page - 1) & ~(page - 1))) mprotect((void *)start, page, PROT_READ);
        }
        l->done = 1;
    }
    return 1;
}

/** Android's function in the table of [name] becomes ours; whether it was there. */
READER(jboolean) JNICALL Java_com_directgames_beam_Tap_into(JNIEnv *env, jclass c, jstring name) {
    (void)c;
    struct look l = {(*env)->GetStringUTFChars(env, name, NULL), 0};
    if (!l.name) return JNI_FALSE;
    dl_iterate_phdr(lead, &l);
    (*env)->ReleaseStringUTFChars(env, name, l.name);
    if (!l.done) __android_log_print(ANDROID_LOG_WARN, "DirectGames", "the sound of the Mac engine was not found");
    return l.done ? JNI_TRUE : JNI_FALSE;
}
