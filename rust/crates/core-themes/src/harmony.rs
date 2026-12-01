//! Custom-theme color harmony schemes and editor surface derivation.
//!
//! Used by the custom theme editor: given an accent color, an appearance
//! mode and a harmony scheme, derives background, card and text colors.

/// Appearance mode of a custom theme.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ThemeAppearance {
    Dark,
    /// Pure black background (OLED).
    Amoled,
    Light,
}

/// Relationship between the accent hue and the background hue.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ThemeHarmony {
    /// Background shares the accent hue.
    Monochrome,
    /// Background hue is a neighbour of the accent hue.
    Analogous,
    /// Background hue is opposite the accent hue.
    Complementary,
    /// Background hue is next to the opposite of the accent hue.
    Split,
    /// Background is (almost) colorless.
    Neutral,
}

impl ThemeHarmony {
    pub const ALL: [ThemeHarmony; 5] = [
        ThemeHarmony::Monochrome,
        ThemeHarmony::Analogous,
        ThemeHarmony::Complementary,
        ThemeHarmony::Split,
        ThemeHarmony::Neutral,
    ];

    /// Fixed hue offset used by the editor's surface derivation.
    fn editor_hue_offset(self) -> f32 {
        match self {
            ThemeHarmony::Monochrome | ThemeHarmony::Neutral => 0.0,
            ThemeHarmony::Analogous => 35.0,
            ThemeHarmony::Complementary => 180.0,
            ThemeHarmony::Split => 150.0,
        }
    }
}

/// Background, card and text colors derived for the editor (`#RRGGBB`).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ThemeSurfaces {
    pub background_hex: String,
    pub card_hex: String,
    pub text_hex: String,
}

/// Converts ARGB to HSV (`hue 0..360, saturation 0..1, value 0..1`),
/// matching `android.graphics.Color.colorToHSV`.
pub fn argb_to_hsv(argb: u32) -> (f32, f32, f32) {
    let r = ((argb >> 16) & 0xFF) as f32 / 255.0;
    let g = ((argb >> 8) & 0xFF) as f32 / 255.0;
    let b = (argb & 0xFF) as f32 / 255.0;
    let max = r.max(g).max(b);
    let min = r.min(g).min(b);
    let d = max - min;
    let s = if max > 0.0 { d / max } else { 0.0 };
    let h = if d <= f32::EPSILON {
        0.0
    } else if max == r {
        60.0 * ((g - b) / d)
    } else if max == g {
        60.0 * ((b - r) / d + 2.0)
    } else {
        60.0 * ((r - g) / d + 4.0)
    };
    (h.rem_euclid(360.0), s, max)
}

/// Converts HSV to opaque ARGB, matching `android.graphics.Color.HSVToColor`.
pub fn hsv_to_argb(h: f32, s: f32, v: f32) -> u32 {
    let h = h.clamp(0.0, 360.0).rem_euclid(360.0);
    let s = s.clamp(0.0, 1.0);
    let v = v.clamp(0.0, 1.0);
    let c = v * s;
    let x = c * (1.0 - ((h / 60.0).rem_euclid(2.0) - 1.0).abs());
    let m = v - c;
    let (r1, g1, b1) = match (h / 60.0) as u32 {
        0 => (c, x, 0.0),
        1 => (x, c, 0.0),
        2 => (0.0, c, x),
        3 => (0.0, x, c),
        4 => (x, 0.0, c),
        _ => (c, 0.0, x),
    };
    let to8 = |v: f32| ((v + m) * 255.0).round().clamp(0.0, 255.0) as u32;
    0xFF00_0000 | (to8(r1) << 16) | (to8(g1) << 8) | to8(b1)
}

pub(crate) fn argb_to_hex(argb: u32) -> String {
    format!("#{:06X}", argb & 0x00FF_FFFF)
}

/// Derives background, card and text colors from an accent for the custom
/// theme editor. `intensity`, `depth` and `contrast` are the editor's
/// slider values in `0.0..=1.0`.
pub fn derive_theme_surfaces(
    accent_argb: u32,
    appearance: ThemeAppearance,
    harmony: ThemeHarmony,
    intensity: f32,
    depth: f32,
    contrast: f32,
) -> ThemeSurfaces {
    let (accent_hue, _, _) = argb_to_hsv(accent_argb);
    let target_hue = (accent_hue + harmony.editor_hue_offset()) % 360.0;
    let neutral = harmony == ThemeHarmony::Neutral;
    let sat_scale = if neutral { 0.04 } else { intensity };
    let hex = |s: f32, v: f32| argb_to_hex(hsv_to_argb(target_hue, s, v));

    match appearance {
        ThemeAppearance::Amoled => {
            let c_val = (0.06 + 0.14 * contrast).clamp(0.05, 0.24);
            let c_sat = if neutral {
                0.03
            } else {
                (0.28 * sat_scale).clamp(0.0, 0.45)
            };
            ThemeSurfaces {
                background_hex: "#000000".to_owned(),
                card_hex: hex(c_sat, c_val),
                text_hex: "#FFFFFF".to_owned(),
            }
        }
        ThemeAppearance::Dark => {
            let b_val = (0.05 + 0.11 * depth).clamp(0.04, 0.18);
            let b_sat = if neutral {
                0.04
            } else {
                (0.38 * sat_scale).clamp(0.0, 0.55)
            };
            let c_val = (b_val + 0.04 + 0.12 * contrast).clamp(0.10, 0.30);
            let c_sat = if neutral {
                0.05
            } else {
                (0.32 * sat_scale).clamp(0.0, 0.50)
            };
            ThemeSurfaces {
                background_hex: hex(b_sat, b_val),
                card_hex: hex(c_sat, c_val),
                text_hex: "#F8FAFC".to_owned(),
            }
        }
        ThemeAppearance::Light => {
            let b_val = (0.99 - 0.06 * depth).clamp(0.91, 0.99);
            let b_sat = if neutral {
                0.02
            } else {
                (0.12 * sat_scale).clamp(0.0, 0.22)
            };
            let c_val = (b_val - 0.03 - 0.08 * contrast).clamp(0.82, 0.95);
            let c_sat = if neutral {
                0.03
            } else {
                (0.16 * sat_scale).clamp(0.0, 0.28)
            };
            ThemeSurfaces {
                background_hex: hex(b_sat, b_val),
                card_hex: hex(c_sat, c_val),
                text_hex: "#18181B".to_owned(),
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hsv_roundtrip_matches_android_semantics() {
        assert_eq!(hsv_to_argb(0.0, 1.0, 1.0), 0xFFFF_0000);
        assert_eq!(hsv_to_argb(120.0, 1.0, 1.0), 0xFF00_FF00);
        assert_eq!(hsv_to_argb(240.0, 1.0, 1.0), 0xFF00_00FF);
        assert_eq!(hsv_to_argb(360.0, 1.0, 1.0), 0xFFFF_0000);
        for argb in [0xFFA8_55F7, 0xFF3D_AEE9, 0xFF14_1022, 0xFFFF_FFFF] {
            let (h, s, v) = argb_to_hsv(argb);
            assert_eq!(hsv_to_argb(h, s, v), argb);
        }
    }

    #[test]
    fn amoled_background_is_black() {
        let s = derive_theme_surfaces(
            0xFFA8_55F7,
            ThemeAppearance::Amoled,
            ThemeHarmony::Analogous,
            0.8,
            0.0,
            0.55,
        );
        assert_eq!(s.background_hex, "#000000");
        assert_eq!(s.text_hex, "#FFFFFF");
    }

    #[test]
    fn harmony_changes_background_hue() {
        let accent = 0xFFA8_55F7;
        let bg_hue = |h: ThemeHarmony| {
            let s = derive_theme_surfaces(accent, ThemeAppearance::Dark, h, 0.8, 0.55, 0.55);
            let v = u32::from_str_radix(s.background_hex.trim_start_matches('#'), 16).unwrap_or(0);
            argb_to_hsv(0xFF00_0000 | v).0
        };
        let accent_hue = argb_to_hsv(accent).0;
        let mono = bg_hue(ThemeHarmony::Monochrome);
        let comp = bg_hue(ThemeHarmony::Complementary);
        assert!(crate::hue_distance(mono, accent_hue) < 8.0);
        assert!(crate::hue_distance(comp, accent_hue) > 160.0);
    }

    #[test]
    fn neutral_background_is_nearly_grey() {
        let s = derive_theme_surfaces(
            0xFFFF_2E93,
            ThemeAppearance::Light,
            ThemeHarmony::Neutral,
            1.0,
            0.5,
            0.5,
        );
        let v = u32::from_str_radix(s.background_hex.trim_start_matches('#'), 16).unwrap_or(0);
        assert!(argb_to_hsv(0xFF00_0000 | v).1 <= 0.03);
    }
}
