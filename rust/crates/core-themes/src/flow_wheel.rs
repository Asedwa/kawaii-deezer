//! Colours of the Flow wheel, derived from the theme accent.

use crate::{argb_to_oklch, contrast_ratio, oklch_to_argb, Oklch};

const WHITE: u32 = 0xFFFF_FFFF;
/// WCAG AA for the small labels on the discs.
const MIN_LABEL_CONTRAST: f32 = 4.5;
/// Starting point; `disc` darkens it only as far as the labels need.
const DISC_LIGHTNESS: f32 = 0.58;
const MAX_DISC_CHROMA: f32 = 0.2;
/// Accents with less chroma than this look washed out.
const FADED_CHROMA: f32 = 0.13;
const FADED_LIGHTNESS_GAP: f32 = 0.2;
const HUE_STEP: f32 = 65.0;
/// Orange to olive turns brown at the depth of a disc, so a companion avoids it.
const MUDDY_HUES: std::ops::Range<f32> = 45.0..130.0;

const SCRIM_LIGHTNESS: f32 = 0.16;
const MAX_SCRIM_CHROMA: f32 = 0.025;

/// Opaque wheel colours that carry white labels; moods and genres stay tellable apart.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct FlowWheelColors {
    pub mood_argb: u32,
    pub genre_argb: u32,
    /// Backdrop behind the wheel; the caller decides how much shines through.
    pub scrim_argb: u32,
}

/// Works for any accent, since custom themes let people pick one freely.
pub fn flow_wheel_colors(accent_argb: u32) -> FlowWheelColors {
    let accent = argb_to_oklch(accent_argb);
    let chroma = accent.c.min(MAX_DISC_CHROMA);
    // Hue alone cannot separate pale or grey discs, so lightness takes over as colour fades.
    let faded = (1.0 - accent.c / FADED_CHROMA).clamp(0.0, 1.0);
    FlowWheelColors {
        mood_argb: disc(
            DISC_LIGHTNESS - FADED_LIGHTNESS_GAP * faded,
            chroma,
            accent.h,
        ),
        genre_argb: disc(DISC_LIGHTNESS, chroma, companion_hue(accent.h)),
        scrim_argb: disc(SCRIM_LIGHTNESS, accent.c.min(MAX_SCRIM_CHROMA), accent.h),
    }
}

fn companion_hue(hue: f32) -> f32 {
    let forward = (hue + HUE_STEP).rem_euclid(360.0);
    if MUDDY_HUES.contains(&forward) {
        (hue - HUE_STEP).rem_euclid(360.0)
    } else {
        forward
    }
}

/// Darkens the colour until white labels are readable on it.
fn disc(lightness: f32, chroma: f32, hue: f32) -> u32 {
    let mut l = lightness;
    loop {
        let argb = oklch_to_argb(Oklch {
            l,
            c: chroma,
            h: hue,
        });
        if l <= 0.2 || contrast_ratio(argb, WHITE) >= MIN_LABEL_CONTRAST {
            return argb;
        }
        l -= 0.01;
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::hue_distance;

    /// Custom themes accept any accent, so walk the whole RGB cube.
    #[test]
    fn every_accent_gives_readable_and_distinct_discs() {
        let mut closest = (f32::MAX, 0);
        for r in (0..=255).step_by(15) {
            for g in (0..=255).step_by(15) {
                for b in (0..=255).step_by(15) {
                    let accent = 0xFF00_0000 | (r << 16) | (g << 8) | b;
                    let colors = flow_wheel_colors(accent);
                    for argb in [colors.mood_argb, colors.genre_argb, colors.scrim_argb] {
                        assert_eq!(argb >> 24, 0xFF);
                        assert!(
                            contrast_ratio(argb, WHITE) >= MIN_LABEL_CONTRAST,
                            "{accent:08X} -> {argb:08X}"
                        );
                    }
                    for argb in [colors.mood_argb, colors.genre_argb] {
                        assert!(
                            contrast_ratio(argb, colors.scrim_argb) >= 1.8,
                            "{accent:08X}: {argb:08X} sinks into the backdrop"
                        );
                    }
                    let apart = distance(colors.mood_argb, colors.genre_argb);
                    if apart < closest.0 {
                        closest = (apart, accent);
                    }
                }
            }
        }
        assert!(
            closest.0 >= 0.08,
            "{:08X}: only {} apart",
            closest.1,
            closest.0
        );
    }

    fn distance(a: u32, b: u32) -> f32 {
        let (a, b) = (argb_to_oklch(a), argb_to_oklch(b));
        let (ah, bh) = (a.h.to_radians(), b.h.to_radians());
        let da = a.c * ah.cos() - b.c * bh.cos();
        let db = a.c * ah.sin() - b.c * bh.sin();
        (a.l - b.l).hypot(da.hypot(db))
    }

    #[test]
    fn mood_disc_keeps_the_accent_hue_and_the_genre_disc_leaves_it() {
        for accent in [0xFF3D_AEE9, 0xFFE9_3D58, 0xFF8B_5CF6, 0xFF2E_CC71] {
            let hue = argb_to_oklch(accent).h;
            let colors = flow_wheel_colors(accent);
            let mood = argb_to_oklch(colors.mood_argb).h;
            let genre = argb_to_oklch(colors.genre_argb).h;
            assert!(hue_distance(hue, mood) < 12.0, "{accent:08X}: {hue} {mood}");
            assert!(
                hue_distance(mood, genre) > 35.0,
                "{accent:08X}: {mood} {genre}"
            );
        }
    }
}
