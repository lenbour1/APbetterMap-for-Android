//! Euclidean distance transform for dense trail coverage, independent of the UI.
use jni_sys::{jboolean, jclass, jobject, JNIEnv};

const SIDE: usize = 1024;
const SIZE: usize = SIDE * SIDE;

fn expand(pixels: &mut [u8], horizontal: &mut [u16], radius: f32) {
    // Any horizontal distance above 255 pixels is outside even the largest footprint.
    for (row, distances) in pixels
        .chunks_exact(SIDE)
        .zip(horizontal.chunks_exact_mut(SIDE))
    {
        let mut gap = 255u16;
        for (src, d) in row.iter().zip(distances.iter_mut()) {
            gap = if *src != 0 { 0 } else { (gap + 1).min(255) };
            *d = gap;
        }
        gap = 255;
        for d in distances.iter_mut().rev() {
            gap = (*d).min(gap + 1);
            *d = gap * gap;
        }
    }

    // Each row contributes dx² + (y - row)². Keep the lower envelope of these
    // parabolas and the coordinate where each becomes nearer than its predecessor.
    let mut rows = [0usize; SIDE];
    let mut start = [0f32; SIDE];
    // Compensate for the 1.5 px centre line and blend just the outer pixel.
    let edge = radius + 0.25;
    let outer = edge * edge;
    let inner = (edge - 1.0) * (edge - 1.0);
    for x in 0..SIDE {
        let mut count = 0;
        for y in 0..SIDE {
            let squared = i32::from(horizontal[y * SIDE + x]);
            if squared as f32 >= outer {
                continue;
            }
            let mut cross = 0.0;
            while count > 0 {
                let prev = rows[count - 1];
                let diff = squared + (y * y) as i32
                    - i32::from(horizontal[prev * SIDE + x])
                    - (prev * prev) as i32;
                cross = diff as f32 / (2.0 * (y - prev) as f32);
                if cross > start[count - 1] {
                    break;
                }
                count -= 1;
            }
            rows[count] = y;
            start[count] = if count == 0 { 0.0 } else { cross };
            count += 1;
        }
        if count == 0 {
            continue;
        }
        let mut i = 0;
        for y in 0..SIDE {
            while i + 1 < count && start[i + 1] <= y as f32 {
                i += 1;
            }
            let row = rows[i];
            let dy = y as i32 - row as i32;
            let d = (i32::from(horizontal[row * SIDE + x]) + dy * dy) as f32;
            pixels[y * SIDE + x] = if d <= inner {
                255
            } else if d >= outer {
                0
            } else {
                ((edge - d.sqrt()) * 255.0).round() as u8
            };
        }
    }
}

/// # Safety
/// Android supplies the current thread's JNI environment. The Java worker owns
/// the writable direct byte buffer exclusively until this call returns.
#[no_mangle]
pub unsafe extern "system" fn Java_app_apbettermap_mobile_TrailCoverage_expand(
    env: *mut JNIEnv,
    _class: jclass,
    buffer: jobject,
    radius: f32,
) -> jboolean {
    if buffer.is_null() || !(1.0..=120.0).contains(&radius) {
        return 0;
    }
    let api = &**env;
    let Some(capacity) = api.GetDirectBufferCapacity else {
        return 0;
    };
    let Some(address) = api.GetDirectBufferAddress else {
        return 0;
    };
    if capacity(env, buffer) < (SIZE * 3) as i64 {
        return 0;
    }
    let ptr = address(env, buffer) as *mut u8;
    if ptr.is_null() || ptr.align_offset(2) != 0 {
        return 0;
    }
    // The alpha plane and the scratch plane occupy disjoint, checked ranges.
    let pixels = std::slice::from_raw_parts_mut(ptr, SIZE);
    let distances = std::slice::from_raw_parts_mut(ptr.add(SIZE) as *mut u16, SIZE);
    expand(pixels, distances, radius);
    1
}
