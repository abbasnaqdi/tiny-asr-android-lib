//! Android/Linux big-core affinity helper. Reading `/sys/devices/system/cpu/cpuN/cpu_capacity`
//! and calling `sched_setaffinity` on the calling thread lets upstream's built-in thread pool
//! stay on the fast cluster (the extra threads inherit this thread's affinity).

pub fn big_cores_from_capacities(caps: &[(usize, i32)]) -> Vec<usize> {
    let max = caps.iter().map(|&(_, c)| c).max().unwrap_or(0);
    if max <= 0 {
        return Vec::new();
    }
    caps.iter()
        .filter(|&&(_, c)| c > 0 && (c as i64) * 10 >= (max as i64) * 9)
        .map(|&(cpu, _)| cpu)
        .collect()
}

#[cfg(any(target_os = "linux", target_os = "android"))]
fn read_capacities() -> Vec<(usize, i32)> {
    let mut caps = Vec::new();
    for cpu in 0..=255usize {
        let path = format!("/sys/devices/system/cpu/cpu{cpu}/cpu_capacity");
        match std::fs::read_to_string(&path) {
            Ok(s) => caps.push((cpu, s.trim().parse::<i32>().unwrap_or(0))),
            Err(_) => break,
        }
    }
    caps
}

pub fn pin_to_big_cores() -> u32 {
    #[cfg(any(target_os = "linux", target_os = "android"))]
    {
        let caps = read_capacities();
        let big = big_cores_from_capacities(&caps);
        if big.is_empty() {
            return 0;
        }
        let mut mask = [0u8; 128];
        for &cpu in &big {
            if cpu < mask.len() * 8 {
                mask[cpu / 8] |= 1 << (cpu % 8);
            }
        }
        unsafe extern "C" {
            fn sched_setaffinity(pid: i32, cpusetsize: usize, mask: *const u8) -> i32;
        }
        let ok = unsafe { sched_setaffinity(0, mask.len(), mask.as_ptr()) } == 0;
        if ok {
            big.len() as u32
        } else {
            0
        }
    }
    #[cfg(not(any(target_os = "linux", target_os = "android")))]
    {
        0
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn selects_top_cluster() {
        assert_eq!(big_cores_from_capacities(&[(0, 400), (1, 400), (2, 1024), (3, 1024), (4, 950)]), vec![2, 3, 4]);
        assert_eq!(big_cores_from_capacities(&[(0, 1024)]), vec![0]);
        assert!(big_cores_from_capacities(&[]).is_empty());
        assert!(big_cores_from_capacities(&[(0, 0), (1, 0)]).is_empty());
    }
    #[test]
    fn pin_returns_count_without_panic() {
        let n = pin_to_big_cores();
        assert!(n < 1024);
    }
}
