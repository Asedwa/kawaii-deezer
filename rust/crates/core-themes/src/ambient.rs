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
        rays: Some(AmbientRays {
            x: 0.5,
            y: 0.40,
            count: 14,
            slots_per_loop: 2,
            tone: AmbientTone::Soft,
            alpha: 0.13,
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
            0.40,
            0.70,
            0.20,
        )],
        ..AmbientScene::default()
    }
}

fn cloud_night() -> AmbientScene {
    let mut sprites = vec![
        AmbientSprite::still(
            AmbientShape::Glow,
            AmbientTone::Soft,
            0.18,
            0.13,
            0.55,
            0.26,
        ),
        AmbientSprite {
            rotation_deg: 20.0,
            sway_y: 0.008,
            ..AmbientSprite::still(
                AmbientShape::Crescent,
                AmbientTone::Highlight,
                0.18,
                0.13,
                0.085,
                0.36,
            )
        },
    ];
    sprites.extend(sky_stars(34, 11, 0.70));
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
        sprites,
        clouds: vec![
            layer(
                0.70,
                0.15,
                0.27,
                vec![1.0, 0.8],
                -1,
                AmbientTone::Deep,
                0.80,
            ),
            layer(
                0.775,
                0.17,
                0.31,
                vec![0.85, 1.1, 0.95],
                -1,
                AmbientTone::Mid,
                0.72,
            ),
            layer(
                0.85,
                0.19,
                0.36,
                vec![1.05, 0.8, 1.15, 0.9],
                -1,
                AmbientTone::Soft,
                0.62,
            ),
        ],
        ..AmbientScene::default()
    }
}

fn kawaii_confetti() -> AmbientScene {
    const COUNT: u32 = 28;
    let sprites = (0..COUNT)
        .map(|i| {
            let (x, y) = scatter(i, COUNT, 23);
            let shape = pick(
                [
                    AmbientShape::Heart,
                    AmbientShape::Sparkle,
                    AmbientShape::Star,
                ],
                i,
            );
            let tone = pick(
                [
                    AmbientTone::Soft,
                    AmbientTone::Highlight,
                    AmbientTone::Bright,
                    AmbientTone::Mid,
                ],
                i,
            );
            // Hearts only rock; a spinning heart reads as clutter.
            let spin_turns = if shape == AmbientShape::Heart {
                0
            } else {
                pick([1, -1], i / 3)
            };
            AmbientSprite {
                rotation_deg: noise_in(i, 24, -24.0, 24.0),
                travel_y: 1,
                sway_x: noise_in(i, 25, 0.02, 0.06),
                sway_cycles: pick([1, 2], i),
                sway_phase: noise(i, 26) * std::f32::consts::TAU,
                spin_turns,
                twinkle: 0.35,
                twinkle_cycles: 3,
                ..AmbientSprite::still(
                    shape,
                    tone,
                    x,
                    wrap_range(y),
                    noise_in(i, 27, 0.016, 0.034),
                    0.36,
                )
            }
        })
        .collect();
    AmbientScene {
        sprites,
        ..AmbientScene::default()
    }
}

fn note_staff() -> AmbientScene {
    const NOTES_PER_STAFF: u32 = 6;
    let staff = |y, waves, cycles, tone| AmbientStaff {
        y,
        amplitude: 0.045,
        waves,
        cycles,
        line_gap: 0.028,
        line_width: 0.0035,
        tone,
        alpha: 0.30,
    };
    let staves = vec![
        staff(0.22, 1.0, 2, AmbientTone::Soft),
        staff(0.72, 1.25, -2, AmbientTone::Mid),
    ];
    let mut sprites = vec![AmbientSprite::still(
        AmbientShape::Glow,
        AmbientTone::Soft,
        0.5,
        0.22,
        0.75,
        0.16,
    )];
    for (row, staff) in staves.iter().enumerate() {
        for i in 0..NOTES_PER_STAFF {
            let id = row as u32 * NOTES_PER_STAFF + i;
            let x = (i as f32 + 0.5) / NOTES_PER_STAFF as f32;
            sprites.push(AmbientSprite {
                // Same phase as the staff at this x, so the note rides the wave.
                offset_y: (noise(id, 31) * 4.0).round() * staff.line_gap - 2.0 * staff.line_gap,
                rotation_deg: noise_in(id, 32, -10.0, 10.0),
                sway_y: staff.amplitude,
                sway_cycles: -staff.cycles,
                sway_phase: staff.waves * x * std::f32::consts::TAU,
                hop: 0.035,
                hop_cycles: 11,
                ..AmbientSprite::still(
                    pick([AmbientShape::Note, AmbientShape::BeamedNotes], id),
                    pick([AmbientTone::Highlight, AmbientTone::Bright], id / 2),
                    x,
                    staff.y,
                    0.020,
                    0.50,
                )
            });
        }
    }
    AmbientScene {
        staves,
        sprites,
        ..AmbientScene::default()
    }
}

fn sakura() -> AmbientScene {
    const COUNT: u32 = 24;
    let mut sprites = vec![
        AmbientSprite::still(
            AmbientShape::Glow,
            AmbientTone::Soft,
            0.15,
            0.05,
            0.75,
            0.22,
        ),
        AmbientSprite::still(AmbientShape::Glow, AmbientTone::Mid, 0.90, 0.85, 0.65, 0.14),
    ];
    sprites.extend((0..COUNT).map(|i| {
        let (x, y) = scatter(i, COUNT, 41);
        AmbientSprite {
            rotation_deg: noise_in(i, 42, 0.0, 360.0),
            travel_x: 1,
            travel_y: pick([1, 2], i),
            sway_x: noise_in(i, 43, 0.02, 0.05),
            sway_y: 0.012,
            sway_cycles: pick([2, 3], i / 2),
            sway_phase: noise(i, 44) * std::f32::consts::TAU,
            spin_turns: pick([1, -2, 2], i),
            flutter_cycles: pick([3, 4, 5], i),
            ..AmbientSprite::still(
                AmbientShape::Petal,
                pick(
                    [
                        AmbientTone::Soft,
                        AmbientTone::Highlight,
                        AmbientTone::Bright,
                    ],
                    i,
                ),
                wrap_range(x),
                wrap_range(y),
                noise_in(i, 45, 0.018, 0.034),
                0.42,
            )
        }
    }));
    AmbientScene {
        sprites,
        ..AmbientScene::default()
    }
}

fn bubbles() -> AmbientScene {
    const COUNT: u32 = 18;
    let mut sprites = vec![AmbientSprite::still(
        AmbientShape::Glow,
        AmbientTone::Mid,
        0.5,
        1.0,
        0.90,
        0.24,
    )];
    sprites.extend((0..COUNT).map(|i| {
        let (x, y) = scatter(i, COUNT, 51);
        // Small bubbles rise faster so the big ones stay calm.
        let small = i % 3 != 0;
        let size = if small {
            noise_in(i, 52, 0.014, 0.032)
        } else {
            noise_in(i, 52, 0.045, 0.075)
        };
        AmbientSprite {
            travel_y: if small { -2 } else { -1 },
            sway_x: noise_in(i, 53, 0.015, 0.04),
            sway_cycles: pick([2, 3], i),
            sway_phase: noise(i, 54) * std::f32::consts::TAU,
            ..AmbientSprite::still(
                AmbientShape::Bubble,
                pick(
                    [
                        AmbientTone::Highlight,
                        AmbientTone::Soft,
                        AmbientTone::Bright,
                    ],
                    i,
                ),
                x,
                wrap_range(y),
                size,
                0.46,
            )
        }
    }));
    AmbientScene {
        sprites,
        ..AmbientScene::default()
    }
}

fn shooting_stars() -> AmbientScene {
    const METEORS: u32 = 5;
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
    sprites.extend(sky_stars(46, 61, 1.0));
    let meteors = (0..METEORS)
        .map(|i| AmbientMeteor {
            x: noise_in(i, 62, 0.45, 1.05),
            y: noise_in(i, 63, 0.02, 0.50),
            dx: -0.75,
            dy: 0.42,
            tail: noise_in(i, 64, 0.22, 0.34),
            start: (i as f32 + 0.6 * noise(i, 65)) / METEORS as f32,
            duration: 0.055,
            alpha: 0.70,
        })
        .collect();
    AmbientScene {
        sprites,
        meteors,
        ..AmbientScene::default()
    }
}

fn snow_night() -> AmbientScene {
    // (count, min size, max size, falls per loop, alpha) from far to near.
    const DEPTHS: [(u32, f32, f32, i32, f32); 3] = [
        (34, 0.0035, 0.0055, 1, 0.34),
        (22, 0.0070, 0.0100, 2, 0.46),
        (11, 0.0130, 0.0190, 3, 0.40),
    ];
    let mut sprites = vec![AmbientSprite::still(
        AmbientShape::Glow,
        AmbientTone::Soft,
        0.5,
        0.0,
        0.95,
        0.22,
    )];
    for (depth, (count, min, max, falls, alpha)) in DEPTHS.into_iter().enumerate() {
        let seed = 71 + depth as u32 * 10;
        sprites.extend((0..count).map(|i| {
            let (x, y) = scatter(i, count, seed);
            AmbientSprite {
                travel_y: falls,
                sway_x: noise_in(i, seed + 1, 0.01, 0.035),
                sway_cycles: pick([1, 2, 3], i),
                sway_phase: noise(i, seed + 2) * std::f32::consts::TAU,
                ..AmbientSprite::still(
                    AmbientShape::Dot,
                    AmbientTone::Highlight,
                    x,
                    wrap_range(y),
                    noise_in(i, seed + 3, min, max),
                    alpha,
                )
            }
        }));
    }
    AmbientScene {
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
