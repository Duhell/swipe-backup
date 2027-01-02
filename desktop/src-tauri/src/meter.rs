use serde::Serialize;
use std::{
    sync::{
        Arc, Mutex, Weak,
        atomic::{AtomicU64, Ordering},
    },
    time::Instant,
};

pub struct Transfer {
    total: u64,
    started: Instant,
    bytes: AtomicU64,
}

impl Transfer {
    pub fn update(&self, bytes: u64) {
        self.bytes.store(bytes, Ordering::Relaxed);
    }
}

#[derive(Default)]
pub struct Meter(Mutex<Vec<Weak<Transfer>>>);

#[derive(Serialize)]
pub struct Progress {
    pub speed: u64,
    pub remaining: u64,
    pub total: u64,
}

impl Meter {
    pub fn start(&self, total: u64) -> Arc<Transfer> {
        let t = Arc::new(Transfer {
            total,
            started: Instant::now(),
            bytes: AtomicU64::new(0),
        });
        let mut active = self.0.lock().unwrap();
        active.retain(|v| v.strong_count() > 0);
        active.push(Arc::downgrade(&t));
        t
    }

    pub fn progress(&self) -> Option<Progress> {
        let mut p = Progress {
            speed: 0,
            remaining: 0,
            total: 0,
        };
        for t in self.0.lock().unwrap().iter().filter_map(Weak::upgrade) {
            let received = t.bytes.load(Ordering::Relaxed);
            p.speed += (received as f64 / t.started.elapsed().as_secs_f64().max(0.1)) as u64;
            p.remaining += t.total - received;
            p.total += t.total;
        }
        (p.total > 0).then_some(p)
    }
}

#[test]
fn concurrent_transfers_clear_on_drop() {
    let meter = Meter::default();
    let a = meter.start(100);
    let b = meter.start(50);
    a.update(30);
    assert_eq!(meter.progress().unwrap().remaining, 120);
    drop(a);
    assert_eq!(meter.progress().unwrap().remaining, 50);
    drop(b);
    assert!(meter.progress().is_none());
}
