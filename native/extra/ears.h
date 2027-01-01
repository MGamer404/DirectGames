// What a game plays, seen in passing: a small file both sides have in their memory. See ears.c.
#pragma once
#include <stdatomic.h>
#include <stdint.h>

#define EARS_MARK 0x32524145u
#define EARS_SLOTS 8
#define EARS_FRAMES 8192u

struct ears_slot {
    _Atomic uint32_t owner;  // 0: free
    uint32_t rate;
    _Atomic int64_t last;    // when something came, in milliseconds
    _Atomic uint32_t wrote;  // frames so far
    uint32_t spare[11];
    int16_t ring[EARS_FRAMES * 2];
};
struct ears {
    _Atomic uint32_t mark, hear, quiet, spare;
    _Atomic int64_t beat;    // the one who listens is still there, in milliseconds
    uint32_t room[10];
    struct ears_slot slot[EARS_SLOTS];
};
