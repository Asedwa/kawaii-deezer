//! Shaped ambient background scenes.
//!
//! A scene is a static recipe: the renderer asks for it once per style and
//! evaluates it at the current loop phase (`0.0..1.0`). All motion is given in
//! whole cycles per loop, so every scene restarts without a visible jump.
//!
//! Positions are fractions of the canvas width/height. Sizes, sways, hops and
//! other lengths are fractions of the smaller canvas side, which the renderer
//! may enlarge by up to 1.6 on wide canvases.

use crate::{blend_argb, relative_luminance};

/// Distance outside the canvas at which travelling sprites wrap around.
pub const AMBIENT_WRAP_MARGIN: f32 = 0.12;

/// Color slot resolved against an [`AmbientPalette`].
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum AmbientTone {
    Soft,
    Deep,
    Mid,
    Bright,
    /// Near-white on dark backgrounds, dark accent on light ones.
    Highlight,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum AmbientShape {
    /// Large blurred light.
    Glow,
    Dot,
    /// Soft radial-bokeh dot for dreamy near-field snow/particles.
    SoftDot,
    Heart,
    Star,
    Sparkle,
    Petal,
    Bubble,
    Note,
    BeamedNotes,
    Crescent,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct AmbientPalette {
    pub soft: u32,
    pub deep: u32,
    pub mid: u32,
    pub bright: u32,
    pub highlight: u32,
}

/// One drawn shape and its looping motion.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct AmbientSprite {
    pub shape: AmbientShape,
    pub tone: AmbientTone,
    pub x: f32,
    pub y: f32,
    /// Constant vertical offset from `y`, in smaller-side units.
    pub offset_y: f32,
    pub size: f32,
    pub rotation_deg: f32,
    /// Full canvas crossings per loop; the sign gives the direction.
    pub travel_x: i32,
    pub travel_y: i32,
    /// Horizontal sway follows cosine, vertical sway follows sine.
    pub sway_x: f32,
    pub sway_y: f32,
    pub sway_cycles: i32,
    pub sway_phase: f32,
    /// Upward bounce height and bounces per loop.
    pub hop: f32,
    pub hop_cycles: i32,
    pub spin_turns: i32,
    /// Gentle oscillation amplitude in degrees around `rotation_deg` (follows `sway_cycles`).
    pub rock_deg: f32,
    /// Edge-on flips per loop, for tumbling petals.
    pub flutter_cycles: i32,
    pub alpha: f32,
    /// Share of `alpha` that fades in and out (`0.0..=1.0`).
    pub twinkle: f32,
    pub twinkle_cycles: i32,
}

impl AmbientSprite {
    const fn still(
        shape: AmbientShape,
        tone: AmbientTone,
        x: f32,
        y: f32,
        size: f32,
        alpha: f32,
    ) -> Self {
        Self {
            shape,
            tone,
            x,
            y,
            offset_y: 0.0,
            size,
            rotation_deg: 0.0,
            travel_x: 0,
            travel_y: 0,
            sway_x: 0.0,
            sway_y: 0.0,
            sway_cycles: 1,
            sway_phase: 0.0,
            hop: 0.0,
            hop_cycles: 0,
            spin_turns: 0,
            rock_deg: 0.0,
            flutter_cycles: 0,
            alpha,
            twinkle: 0.0,
            twinkle_cycles: 0,
        }
    }
}

/// Fan of `count` equal rays separated by gaps of the same width.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct AmbientRays {
    pub x: f32,
    pub y: f32,
    pub count: u32,
    /// Rotation per loop, counted in ray slots (`360 / count` degrees each).
    pub slots_per_loop: i32,
    pub tone: AmbientTone,
    pub alpha: f32,
}

/// Staggered polka dots drifting one tile per loop.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct AmbientDotGrid {
    pub step: f32,
    pub radius: f32,
    pub tone: AmbientTone,
    pub alpha: f32,
}

/// Five waving staff lines: `y + amplitude * sin(TAU * (waves * x - cycles * phase))`.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct AmbientStaff {
    pub y: f32,
    pub amplitude: f32,
    pub waves: f32,
    pub cycles: i32,
    pub line_gap: f32,
    pub line_width: f32,
    pub tone: AmbientTone,
    pub alpha: f32,
}

/// A row of puffy clouds, filled down to the bottom edge.
#[derive(Debug, Clone, PartialEq)]
pub struct AmbientCloudLayer {
    pub y: f32,
    pub size: f32,
    /// Distance between neighbouring clouds.
    pub spacing: f32,
    /// Relative sizes, repeated along the row.
    pub pattern: Vec<f32>,
    /// Whole patterns drifted per loop.
    pub patterns_per_loop: i32,
    pub tone: AmbientTone,
    /// How far the tone is blended towards the background.
    pub background_mix: f32,
    pub alpha: f32,
}

/// A streak visible only between `start` and `start + duration` of the loop.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct AmbientMeteor {
    pub x: f32,
    pub y: f32,
    /// Distance flown, in smaller-side units.
    pub dx: f32,
    pub dy: f32,
    pub tail: f32,
    pub start: f32,
    pub duration: f32,
    pub alpha: f32,
}

/// Layers are drawn in field order; clouds and sprites follow the backdrop.
#[derive(Debug, Clone, PartialEq, Default)]
pub struct AmbientScene {
    /// Natural duration of one seamless loop at 1.0x speed, in milliseconds.
    pub loop_millis: u32,
    pub rays: Option<AmbientRays>,
    pub dot_grid: Option<AmbientDotGrid>,
    pub staves: Vec<AmbientStaff>,
    pub sprites: Vec<AmbientSprite>,
    pub meteors: Vec<AmbientMeteor>,
    pub clouds: Vec<AmbientCloudLayer>,
}

/// Resolves the scene tones for a theme.
pub fn ambient_palette(primary: u32, secondary: u32, background: u32) -> AmbientPalette {
    const WHITE: u32 = 0xFFFF_FFFF;
    const BLACK: u32 = 0xFF00_0000;
    let light = relative_luminance(background) > 0.35;
    let (lift, lift_target) = if light { (0.10, BLACK) } else { (0.16, WHITE) };
    AmbientPalette {
        soft: blend_argb(primary, lift_target, lift),
        deep: blend_argb(primary, background, 0.35),
        mid: blend_argb(primary, secondary, 0.48),
        bright: blend_argb(secondary, lift_target, lift),
        highlight: if light {
            blend_argb(primary, BLACK, 0.30)
        } else {
            blend_argb(primary, WHITE, 0.78)
        },
    }
}

/// Returns the recipe for a shaped scene, or `None` for any other style id.
pub fn ambient_scene(style_id: &str) -> Option<AmbientScene> {
    match style_id {
        "sun_rays" => Some(sun_rays()),
        "cloud_night" => Some(cloud_night()),
        "kawaii_confetti" => Some(kawaii_confetti()),
        "note_staff" => Some(note_staff()),
        "sakura" => Some(sakura()),
        "bubbles" => Some(bubbles()),
        "shooting_stars" => Some(shooting_stars()),
        "snow_night" => Some(snow_night()),
        _ => None,
    }
}

/// Deterministic pseudo-random value in `0.0..1.0`.
fn noise(index: u32, seed: u32) -> f32 {
    let mut h = index
        .wrapping_mul(0x9E37_79B1)
        .wrapping_add(seed.wrapping_mul(0x85EB_CA77))
        .wrapping_add(0x27D4_EB2F);
    h = (h ^ (h >> 15)).wrapping_mul(0x2C1B_3C6D);
    h = (h ^ (h >> 12)).wrapping_mul(0x297A_2D39);
    h ^= h >> 15;
    (h >> 8) as f32 / (1u32 << 24) as f32
}

fn noise_in(index: u32, seed: u32, min: f32, max: f32) -> f32 {
    min + (max - min) * noise(index, seed)
}

/// Evenly spread, slightly jittered point in the unit square.
fn scatter(index: u32, count: u32, seed: u32) -> (f32, f32) {
    const GOLDEN: f32 = 0.618_034;
    let row = (index as f32 + noise(index, seed)) / count as f32;
    let column = (index as f32 * GOLDEN + noise(0, seed ^ 0x55) + 0.08 * noise(index, seed ^ 0xAA))
        .rem_euclid(1.0);
    (column, row)
}

/// Stretches a unit coordinate over the wrap range of a travelling sprite.
fn wrap_range(unit: f32) -> f32 {
    unit * (1.0 + 2.0 * AMBIENT_WRAP_MARGIN) - AMBIENT_WRAP_MARGIN
}

fn pick<T: Copy, const N: usize>(items: [T; N], index: u32) -> T {
    items[index as usize % N]
}

fn sky_stars(count: u32, seed: u32, bottom: f32) -> impl Iterator<Item = AmbientSprite> {
    (0..count).map(move |i| {
        let (x, y) = scatter(i, count, seed);
        let sparkle = i % 4 == 0;
        let (shape, size) = if sparkle {
            (AmbientShape::Sparkle, noise_in(i, seed + 1, 0.012, 0.022))
        } else {
            (AmbientShape::Dot, noise_in(i, seed + 1, 0.0022, 0.0045))
        };
        AmbientSprite {
            sway_phase: noise(i, seed + 2) * std::f32::consts::TAU,
            twinkle: 0.7,
            twinkle_cycles: pick([3, 4, 5], i),
            ..AmbientSprite::still(shape, AmbientTone::Highlight, x, y * bottom, size, 0.55)
        }
    })
}

fn sun_rays() -> AmbientScene {
    AmbientScene {
        loop_millis: 20_000,
        rays: Some(AmbientRays {
            x: 0.5,
            y: 0.36,
            count: 12,
            slots_per_loop: 2,
            tone: AmbientTone::Soft,
            alpha: 0.18,
        }),
        dot_grid: Some(AmbientDotGrid {
            step: 0.105,
            radius: 0.0075,
            tone: AmbientTone::Bright,
            alpha: 0.16,
        }),
        sprites: vec![AmbientSprite::still(
            AmbientShape::Glow,
            AmbientTone::Soft,
            0.5,
            0.36,
            0.78,
            0.24,
        )],
        ..AmbientScene::default()
    }
}

fn cloud_night() -> AmbientScene {
    let mut sprites = vec![
        AmbientSprite::still(
            AmbientShape::Glow,
            AmbientTone::Soft,
            0.82,
            0.14,
            0.52,
            0.25,
        ),
        AmbientSprite {
            rotation_deg: -18.0,
            sway_y: 0.014,
            rock_deg: 5.0,
            ..AmbientSprite::still(
                AmbientShape::Crescent,
                AmbientTone::Highlight,
                0.82,
                0.14,
                0.082,
                0.40,
            )
        },
    ];
    sprites.extend(sky_stars(34, 11, 0.62));
    let layer =
        |y, size, spacing, pattern, patterns_per_loop, tone, background_mix| AmbientCloudLayer {
            y,
            size,
            spacing,
            pattern,
            patterns_per_loop,
            tone,
            background_mix,
            alpha: 0.92,
        };
    AmbientScene {
        loop_millis: 24_000,
        sprites,
        clouds: vec![
            layer(
                0.58,
                0.14,
                0.27,
                vec![1.0, 0.82],
                -1,
                AmbientTone::Deep,
                0.82,
            ),
            layer(
                0.66,
                0.16,
                0.30,
                vec![0.85, 1.12, 0.94],
                -1,
                AmbientTone::Mid,
                0.74,
            ),
            layer(
                0.74,
                0.18,
                0.33,
                vec![1.05, 0.82, 1.15, 0.90],
                -2,
                AmbientTone::Soft,
                0.64,
            ),
        ],
        ..AmbientScene::default()
    }
}

fn kawaii_confetti() -> AmbientScene {
    struct ConfettiLayer {
        count: u32,
        fall: i32,
        min_size: f32,
        max_size: f32,
        min_sway: f32,
        max_sway: f32,
        alpha: f32,
        seed: u32,
    }
    // Two depth layers (far slow/soft, near faster/clearer) create natural parallax.
    const LAYERS: [ConfettiLayer; 2] = [
        ConfettiLayer {
            count: 16,
            fall: 1,
            min_size: 0.013,
            max_size: 0.022,
            min_sway: 0.018,
            max_sway: 0.038,
            alpha: 0.25,
            seed: 23,
        },
        ConfettiLayer {
            count: 14,
            fall: 2,
            min_size: 0.023,
            max_size: 0.036,
            min_sway: 0.028,
            max_sway: 0.055,
            alpha: 0.42,
            seed: 37,
        },
    ];
    let mut sprites = Vec::with_capacity(30);
    for layer in LAYERS {
        for i in 0..layer.count {
            let (x, y) = scatter(i, layer.count, layer.seed);
            let shape = pick(
                [
                    AmbientShape::Heart,
                    AmbientShape::Sparkle,
                    AmbientShape::Star,
                ],
                i + layer.seed,
            );
            let tone = pick(
                [
                    AmbientTone::Soft,
                    AmbientTone::Highlight,
                    AmbientTone::Bright,
                    AmbientTone::Mid,
                ],
                i + layer.seed,
            );
            // Hearts gently rock side to side; stars and sparkles slowly spin.
            let (spin_turns, rock_deg) = if shape == AmbientShape::Heart {
                (0, 16.0)
            } else {
                (pick([1, -1], i / 3), 0.0)
            };
            sprites.push(AmbientSprite {
                rotation_deg: noise_in(i, layer.seed + 1, -18.0, 18.0),
                travel_y: layer.fall,
                sway_x: noise_in(i, layer.seed + 2, layer.min_sway, layer.max_sway),
                sway_cycles: pick([2, 3], i),
                sway_phase: noise(i, layer.seed + 3) * std::f32::consts::TAU,
                spin_turns,
                rock_deg,
                twinkle: 0.35,
                twinkle_cycles: 3,
                ..AmbientSprite::still(
                    shape,
                    tone,
                    x,
                    wrap_range(y),
                    noise_in(i, layer.seed + 4, layer.min_size, layer.max_size),
                    layer.alpha,
                )
            });
        }
    }
    AmbientScene {
        loop_millis: 24_000,
        sprites,
        ..AmbientScene::default()
    }
}

fn note_staff() -> AmbientScene {
    const NOTES_PER_STAFF: u32 = 6;
    let staff = |y, waves, cycles, tone| AmbientStaff {
        y,
        amplitude: 0.042,
        waves,
        cycles,
        line_gap: 0.026,
        line_width: 0.0035,
        tone,
        alpha: 0.30,
    };
    let staves = vec![
        staff(0.24, 1.0, 3, AmbientTone::Soft),
        staff(0.62, 1.25, -3, AmbientTone::Mid),
    ];
    let mut sprites = vec![
        AmbientSprite::still(
            AmbientShape::Glow,
            AmbientTone::Soft,
            0.45,
            0.24,
            0.72,
            0.16,
        ),
        AmbientSprite::still(AmbientShape::Glow, AmbientTone::Mid, 0.55, 0.62, 0.64, 0.13),
    ];
    for (row, staff) in staves.iter().enumerate() {
        for i in 0..NOTES_PER_STAFF {
            let id = row as u32 * NOTES_PER_STAFF + i;
            let jitter = noise_in(id, 30, -0.032, 0.032);
            let x = ((i as f32 + 0.5) / NOTES_PER_STAFF as f32 + jitter).clamp(0.08, 0.92);
            sprites.push(AmbientSprite {
                // Same phase as the staff at this x, so the note rides the wave.
                offset_y: (noise(id, 31) * 4.0).round() * staff.line_gap - 2.0 * staff.line_gap,
                rotation_deg: noise_in(id, 32, -8.0, 8.0),
                sway_y: staff.amplitude,
                sway_cycles: -staff.cycles,
                sway_phase: staff.waves * x * std::f32::consts::TAU,
                hop: 0.028,
                hop_cycles: 10,
                rock_deg: 10.0,
                ..AmbientSprite::still(
                    pick([AmbientShape::Note, AmbientShape::BeamedNotes], id),
                    pick([AmbientTone::Highlight, AmbientTone::Bright], id / 2),
                    x,
                    staff.y,
                    0.021,
                    0.50,
                )
            });
        }
    }
    AmbientScene {
        loop_millis: 20_000,
        staves,
        sprites,
        ..AmbientScene::default()
    }
}

fn sakura() -> AmbientScene {
    // (count, fall, min size, max size, alpha, flutter range start, seed) from far to near.
    const DEPTHS: [(u32, i32, f32, f32, f32, i32, u32); 3] = [
        (10, 1, 0.014, 0.020, 0.25, 4, 41),
        (10, 1, 0.020, 0.028, 0.37, 5, 48),
        (6, 2, 0.028, 0.036, 0.48, 6, 55),
    ];
    let mut sprites = vec![
        AmbientSprite::still(
            AmbientShape::Glow,
            AmbientTone::Soft,
            0.15,
            0.05,
            0.75,
            0.22,
        ),
        AmbientSprite::still(AmbientShape::Glow, AmbientTone::Mid, 0.90, 0.82, 0.65, 0.14),
    ];
    for (count, fall, min_size, max_size, alpha, flutter_base, seed) in DEPTHS {
        sprites.extend((0..count).map(move |i| {
            let (x, y) = scatter(i, count, seed);
            AmbientSprite {
                rotation_deg: noise_in(i, seed + 1, 0.0, 360.0),
                travel_x: 1,
                travel_y: if fall == 1 && i % 3 == 0 { 2 } else { fall },
                sway_x: noise_in(i, seed + 2, 0.022, 0.048),
                sway_y: 0.012,
                sway_cycles: pick([2, 3], i / 2),
                sway_phase: noise(i, seed + 3) * std::f32::consts::TAU,
                spin_turns: pick([1, -2, 2], i),
                flutter_cycles: pick([flutter_base, flutter_base + 1], i),
                ..AmbientSprite::still(
                    AmbientShape::Petal,
                    pick(
                        [
                            AmbientTone::Soft,
                            AmbientTone::Highlight,
                            AmbientTone::Bright,
                        ],
                        i + seed,
                    ),
                    wrap_range(x),
                    wrap_range(y),
                    noise_in(i, seed + 4, min_size, max_size),
                    alpha,
                )
            }
        }));
    }
    AmbientScene {
        loop_millis: 26_000,
        sprites,
        ..AmbientScene::default()
    }
}

fn bubbles() -> AmbientScene {
    struct BubbleTier {
        count: u32,
        rise: i32,
        min_size: f32,
        max_size: f32,
        min_sway: f32,
        max_sway: f32,
        alpha: f32,
        seed: u32,
    }
    const TIERS: [BubbleTier; 3] = [
        BubbleTier {
            count: 8,
            rise: -2,
            min_size: 0.013,
            max_size: 0.024,
            min_sway: 0.015,
            max_sway: 0.030,
            alpha: 0.30,
            seed: 51,
        },
        BubbleTier {
            count: 6,
            rise: -2,
            min_size: 0.026,
            max_size: 0.042,
            min_sway: 0.022,
            max_sway: 0.040,
            alpha: 0.42,
            seed: 57,
        },
        BubbleTier {
            count: 6,
            rise: -1,
            min_size: 0.048,
            max_size: 0.072,
            min_sway: 0.032,
            max_sway: 0.052,
            alpha: 0.48,
            seed: 63,
        },
    ];
    let mut sprites = vec![AmbientSprite::still(
        AmbientShape::Glow,
        AmbientTone::Mid,
        0.5,
        0.95,
        0.88,
        0.22,
    )];
    for tier in TIERS {
        sprites.extend((0..tier.count).map(move |i| {
            let (x, y) = scatter(i, tier.count, tier.seed);
            AmbientSprite {
                travel_y: tier.rise,
                sway_x: noise_in(i, tier.seed + 1, tier.min_sway, tier.max_sway),
                sway_cycles: if tier.rise == -1 { 3 } else { pick([2, 3], i) },
                sway_phase: noise(i, tier.seed + 2) * std::f32::consts::TAU,
                ..AmbientSprite::still(
                    AmbientShape::Bubble,
                    pick(
                        [
                            AmbientTone::Highlight,
                            AmbientTone::Soft,
                            AmbientTone::Bright,
                        ],
                        i + tier.seed,
                    ),
                    x,
                    wrap_range(y),
                    noise_in(i, tier.seed + 3, tier.min_size, tier.max_size),
                    tier.alpha,
                )
            }
        }));
    }
    AmbientScene {
        loop_millis: 24_000,
        sprites,
        ..AmbientScene::default()
    }
}

fn shooting_stars() -> AmbientScene {
    const METEORS: u32 = 6;
    const ANGLES: [(f32, f32); 3] = [(-0.78, 0.42), (-0.68, 0.48), (-0.84, 0.34)];
    let mut sprites = vec![
        AmbientSprite::still(
            AmbientShape::Glow,
            AmbientTone::Deep,
            0.20,
            0.10,
            0.85,
            0.26,
        ),
        AmbientSprite::still(AmbientShape::Glow, AmbientTone::Mid, 0.85, 0.75, 0.75, 0.16),
    ];
    sprites.extend(sky_stars(46, 61, 0.92));
    let meteors = (0..METEORS)
        .map(|i| {
            let (dx, dy) = pick(ANGLES, i);
            AmbientMeteor {
                x: noise_in(i, 62, 0.48, 1.05),
                y: noise_in(i, 63, 0.03, 0.46),
                dx,
                dy,
                tail: noise_in(i, 64, 0.22, 0.34),
                start: (i as f32 + 0.55 * noise(i, 65)) / METEORS as f32,
                duration: 0.036,
                alpha: 0.78,
            }
        })
        .collect();
    AmbientScene {
        loop_millis: 18_000,
        sprites,
        meteors,
        ..AmbientScene::default()
    }
}

fn snow_night() -> AmbientScene {
    struct SnowLayer {
        count: u32,
        shape: AmbientShape,
        min_size: f32,
        max_size: f32,
        drift_x: i32,
        falls: i32,
        min_sway: f32,
        max_sway: f32,
        alpha: f32,
    }
    const DEPTHS: [SnowLayer; 3] = [
        SnowLayer {
            count: 34,
            shape: AmbientShape::Dot,
            min_size: 0.0032,
            max_size: 0.0052,
            drift_x: 0,
            falls: 1,
            min_sway: 0.018,
            max_sway: 0.035,
            alpha: 0.32,
        },
        SnowLayer {
            count: 22,
            shape: AmbientShape::SoftDot,
            min_size: 0.009,
            max_size: 0.014,
            drift_x: 1,
            falls: 2,
            min_sway: 0.025,
            max_sway: 0.048,
            alpha: 0.46,
        },
        SnowLayer {
            count: 12,
            shape: AmbientShape::SoftDot,
            min_size: 0.018,
            max_size: 0.028,
            drift_x: 1,
            falls: 3,
            min_sway: 0.032,
            max_sway: 0.058,
            alpha: 0.42,
        },
    ];
    let mut sprites = vec![AmbientSprite::still(
        AmbientShape::Glow,
        AmbientTone::Soft,
        0.5,
        0.0,
        0.95,
        0.22,
    )];
    for (depth, layer) in DEPTHS.into_iter().enumerate() {
        let seed = 71 + depth as u32 * 10;
        sprites.extend((0..layer.count).map(move |i| {
            let (x, y) = scatter(i, layer.count, seed);
            AmbientSprite {
                travel_x: layer.drift_x,
                travel_y: layer.falls,
                sway_x: noise_in(i, seed + 1, layer.min_sway, layer.max_sway),
                sway_cycles: pick([1, 2, 3], i),
                sway_phase: noise(i, seed + 2) * std::f32::consts::TAU,
                ..AmbientSprite::still(
                    layer.shape,
                    AmbientTone::Highlight,
                    if layer.drift_x != 0 { wrap_range(x) } else { x },
                    wrap_range(y),
                    noise_in(i, seed + 3, layer.min_size, layer.max_size),
                    layer.alpha,
                )
            }
        }));
    }
    AmbientScene {
        loop_millis: 30_000,
        sprites,
        ..AmbientScene::default()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::contrast_ratio;

    const SCENE_IDS: [&str; 8] = [
        "sun_rays",
        "cloud_night",
        "kawaii_confetti",
        "note_staff",
        "sakura",
        "bubbles",
        "shooting_stars",
        "snow_night",
    ];

    fn scenes() -> impl Iterator<Item = (&'static str, AmbientScene)> {
        SCENE_IDS
            .into_iter()
            .map(|id| (id, ambient_scene(id).unwrap_or_default()))
    }

    #[test]
    fn every_scene_id_resolves() {
        for (id, scene) in scenes() {
            assert_ne!(scene, AmbientScene::default(), "{id} is empty");
            assert!(
                (12_000..=36_000).contains(&scene.loop_millis),
                "{id}: loop_millis={} out of range",
                scene.loop_millis
            );
        }
    }

    #[test]
    fn unknown_id_is_none() {
        assert_eq!(ambient_scene("silk_aurora"), None);
        assert_eq!(ambient_scene(""), None);
    }

    #[test]
    fn sprites_wrap_off_screen() {
        for (id, scene) in scenes() {
            for s in scene.sprites {
                let range = -AMBIENT_WRAP_MARGIN..=1.0 + AMBIENT_WRAP_MARGIN;
                assert!(range.contains(&s.x) && range.contains(&s.y), "{id}: {s:?}");
                if s.travel_x != 0 {
                    assert!(s.size + s.sway_x <= AMBIENT_WRAP_MARGIN, "{id}: {s:?}");
                }
                if s.travel_y != 0 {
                    assert!(s.size + s.sway_y <= AMBIENT_WRAP_MARGIN, "{id}: {s:?}");
                }
            }
        }
    }

    #[test]
    fn scenes_stay_translucent() {
        for (id, scene) in scenes() {
            for s in &scene.sprites {
                assert!(s.alpha > 0.0 && s.alpha <= 0.65, "{id}: {s:?}");
                assert!((0.0..=1.0).contains(&s.twinkle), "{id}: {s:?}");
            }
            for c in &scene.clouds {
                assert!(c.background_mix >= 0.6, "{id}: {c:?}");
                assert!(!c.pattern.is_empty(), "{id}: {c:?}");
            }
            for m in &scene.meteors {
                assert!(m.start >= 0.0 && m.start + m.duration <= 1.0, "{id}: {m:?}");
            }
        }
    }

    #[test]
    fn highlight_contrasts_on_light_and_dark() {
        for background in [0xFF1A_0F16, 0xFFFF_F0F6] {
            let palette = ambient_palette(0xFFEC_4899, 0xFFA8_55F7, background);
            assert!(contrast_ratio(palette.highlight, background) >= 3.0);
        }
    }
}
