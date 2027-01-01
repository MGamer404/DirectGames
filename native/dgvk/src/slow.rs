//! Says in the log what a slow game's time goes into: how often it called what takes time or waits, and how
//! long that took. Written every ten seconds, but only while fewer than eight pictures a second come.
//! DG_WATCH=1 switches it on; without that nothing is measured.

use crate::{instance, log};
use ash::vk;
use std::sync::atomic::{AtomicU64, Ordering::Relaxed};
use std::sync::OnceLock;
use std::time::{Duration, Instant};

#[derive(Clone, Copy)]
pub enum What { Fences, Queue, Device, Queries, FenceAsked, Submit, Acquire, Present, Shaders, Memory, Map, Flush, Fetch, Texture, TextureOut, Image, Begin, End }
const NAMES: [&str; 18] = ["wait for fences", "wait for the queue", "wait for the device", "query results", "ask a fence", "submit", "next screen buffer", "present",
    "build shaders", "allocate memory", "map memory", "flush memory", "fetch memory", "load a texture", "read a texture", "make an image", "begin commands", "end commands"];

struct Count { times: AtomicU64, nanos: AtomicU64, most: AtomicU64 }
static COUNTS: [Count; NAMES.len()] = [const { Count { times: AtomicU64::new(0), nanos: AtomicU64::new(0), most: AtomicU64::new(0) } }; NAMES.len()];
/// So that single long waits are told with the thread they happened in, but not for ever.
static LONG: AtomicU64 = AtomicU64::new(0);

pub fn on() -> bool {
    static ON: OnceLock<bool> = OnceLock::new();
    *ON.get_or_init(|| std::env::var_os("DG_WATCH").is_some_and(|v| v != "0"))
}

/// Measures until it is dropped.
pub struct Watch(Option<(What, Instant)>);
pub fn watch(w: What) -> Watch { Watch(on().then(|| (w, Instant::now()))) }

impl Drop for Watch {
    fn drop(&mut self) {
        let Some((w, since)) = self.0 else { return };
        let took = since.elapsed();
        let (c, n) = (&COUNTS[w as usize], took.as_nanos() as u64);
        c.times.fetch_add(1, Relaxed); c.nanos.fetch_add(n, Relaxed); c.most.fetch_max(n, Relaxed);
        if took > Duration::from_millis(400) && LONG.fetch_add(1, Relaxed) < 40 {
            log!("slow: {} took {:.0} ms in thread {}", NAMES[w as usize], took.as_secs_f64() * 1e3, thread());
        }
    }
}

fn thread() -> String {
    // SAFETY: gettid has no conditions.
    let id = unsafe { libc::syscall(libc::SYS_gettid) };
    format!("{} ({id})", std::fs::read_to_string(format!("/proc/self/task/{id}/comm")).unwrap_or_default().trim())
}

/// Called now and then by the thread that tells about shaders.
pub fn tell(since: &mut Instant) {
    if !on() || since.elapsed() < Duration::from_secs(10) { return; }
    let seconds = std::mem::replace(since, Instant::now()).elapsed().as_secs_f64();
    let all: Vec<(u64, u64, u64)> = COUNTS.iter().map(|c| (c.times.swap(0, Relaxed), c.nanos.swap(0, Relaxed), c.most.swap(0, Relaxed))).collect();
    if let Some(l) = line(&all, seconds) { log!("{l}"); }
}

fn line(all: &[(u64, u64, u64)], seconds: f64) -> Option<String> {
    let pictures = all[What::Present as usize].0;
    if pictures == 0 || pictures as f64 / seconds >= 8.0 { return None; }
    let mut order: Vec<usize> = (0..all.len()).filter(|&i| all[i].0 > 0).collect();
    order.sort_by_key(|&i| std::cmp::Reverse(all[i].1));
    let parts: Vec<String> = order.iter().map(|&i| format!("{} {}x {:.0} ms (at most {:.1})", NAMES[i], all[i].0, all[i].1 as f64 / 1e6, all[i].2 as f64 / 1e6)).collect();
    Some(format!("slow: {pictures} pictures in {seconds:.0} s; {}", parts.join(", ")))
}

type Function = unsafe extern "system" fn();

/// Functions that are not ours otherwise.
pub fn function(name: &std::ffi::CStr) -> Option<Function> {
    if !on() { return None; }
    // SAFETY: Vulkan hands out every function as this one pointer type.
    unsafe {
        Some(match name.to_bytes() {
            b"vkWaitForFences" => std::mem::transmute::<vk::PFN_vkWaitForFences, Function>(fences),
            b"vkGetFenceStatus" => std::mem::transmute::<vk::PFN_vkGetFenceStatus, Function>(fence_status),
            b"vkQueueWaitIdle" => std::mem::transmute::<vk::PFN_vkQueueWaitIdle, Function>(queue_idle),
            b"vkDeviceWaitIdle" => std::mem::transmute::<vk::PFN_vkDeviceWaitIdle, Function>(device_idle),
            b"vkGetQueryPoolResults" => std::mem::transmute::<vk::PFN_vkGetQueryPoolResults, Function>(queries),
            _ => return None,
        })
    }
}

unsafe extern "system" fn fences(device: vk::Device, count: u32, list: *const vk::Fence, all: vk::Bool32, timeout: u64) -> vk::Result {
    let _w = watch(What::Fences);
    let Some(d) = instance::device(device) else { return vk::Result::ERROR_DEVICE_LOST };
    (d.raw.fp_v1_0().wait_for_fences)(device, count, list, all, timeout)
}
unsafe extern "system" fn fence_status(device: vk::Device, fence: vk::Fence) -> vk::Result {
    let _w = watch(What::FenceAsked);
    let Some(d) = instance::device(device) else { return vk::Result::ERROR_DEVICE_LOST };
    (d.raw.fp_v1_0().get_fence_status)(device, fence)
}
unsafe extern "system" fn queue_idle(queue: vk::Queue) -> vk::Result {
    let _w = watch(What::Queue);
    let Some(d) = instance::any_device() else { return vk::Result::ERROR_DEVICE_LOST };
    (d.raw.fp_v1_0().queue_wait_idle)(queue)
}
unsafe extern "system" fn device_idle(device: vk::Device) -> vk::Result {
    let _w = watch(What::Device);
    let Some(d) = instance::device(device) else { return vk::Result::ERROR_DEVICE_LOST };
    (d.raw.fp_v1_0().device_wait_idle)(device)
}
unsafe extern "system" fn queries(device: vk::Device, pool: vk::QueryPool, first: u32, count: u32, size: usize, data: *mut std::ffi::c_void, stride: vk::DeviceSize, flags: vk::QueryResultFlags) -> vk::Result {
    let _w = watch(What::Queries);
    let Some(d) = instance::device(device) else { return vk::Result::ERROR_DEVICE_LOST };
    (d.raw.fp_v1_0().get_query_pool_results)(device, pool, first, count, size, data, stride, flags)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_slow_games_are_told() {
        let mut all = vec![(0, 0, 0); NAMES.len()];
        assert_eq!(line(&all, 10.0), None, "nothing is drawn");
        all[What::Present as usize] = (10, 2_000_000, 500_000);
        all[What::Fences as usize] = (10, 9_900_000_000, 1_000_000_000);
        assert_eq!(line(&all, 10.0).unwrap(), "slow: 10 pictures in 10 s; wait for fences 10x 9900 ms (at most 1000.0), present 10x 2 ms (at most 0.5)");
        all[What::Present as usize].0 = 300;
        assert_eq!(line(&all, 10.0), None);
        assert_eq!(NAMES[What::End as usize], "end commands");
    }
}
