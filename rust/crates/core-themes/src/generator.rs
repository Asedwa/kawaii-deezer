use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

use crate::artwork_color::{argb_to_hsl, hue_distance, oklch_to_argb, Oklch};
use crate::harmony::{argb_to_hex, ThemeAppearance, ThemeHarmony};
use crate::CustomThemeSpec;

static ENTROPY_COUNTER: AtomicU64 = AtomicU64::new(0x9E37_79B9_7F4A_7C15);

struct Rng(u64);

impl Rng {
    fn from_entropy() -> Self {
        let nanos = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_nanos() as u64)
            .unwrap_or(0x517C_C1B7_2722_0A95);
        let count = ENTROPY_COUNTER.fetch_add(1, Ordering::Relaxed);
        let mut seed = nanos ^ count.wrapping_mul(0xBF58_476D_1CE4_E5B9);
        if seed == 0 {
            seed = 0x9E37_79B9_7F4A_7C15;
        }
        Self(seed)
    }

    fn next_u64(&mut self) -> u64 {
        self.0 = self.0.wrapping_add(0x9E37_79B9_7F4A_7C15);
        let mut z = self.0;
        z = (z ^ (z >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
        z = (z ^ (z >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
        z ^ (z >> 31)
    }

    fn next_f32(&mut self) -> f32 {
        ((self.next_u64() >> 40) as f32) / ((1u64 << 24) as f32)
    }

    fn range_f32(&mut self, min: f32, max: f32) -> f32 {
        min + (max - min) * self.next_f32()
    }

    fn index(&mut self, len: usize) -> usize {
        (self.next_u64() as usize) % len
    }
}

/// WCAG relative luminance of an opaque ARGB color.
pub fn relative_luminance(argb: u32) -> f32 {
    let channel = |shift: u32| {
        let c = ((argb >> shift) & 0xFF) as f32 / 255.0;
        if c <= 0.039_28 {
            c / 12.92
        } else {
            ((c + 0.055) / 1.055).powf(2.4)
        }
    };
    0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
}

/// WCAG contrast ratio between two opaque ARGB colors.
pub fn contrast_ratio(a: u32, b: u32) -> f32 {
    let (la, lb) = (relative_luminance(a), relative_luminance(b));
    (la.max(lb) + 0.05) / (la.min(lb) + 0.05)
}

fn contrast(a: u32, b: u32) -> f32 {
    contrast_ratio(a, b)
}

/// Inclusive OKLCH ranges describing one visual archetype.
#[derive(Debug, Clone, Copy)]
struct Style {
    bg_l: (f32, f32),
    bg_c: (f32, f32),
    accent_l: (f32, f32),
    accent_c: (f32, f32),
    /// Card lightness offset from the background (negative = darker).
    card_dl: (f32, f32),
}

/// Dark archetypes: near-black, deep jewel tones, pastel night, earthy,
/// neon on black and monochrome tinted.
const DARK_STYLES: [Style; 6] = [
    // Midnight: almost neutral dark base, vivid accent.
    Style {
        bg_l: (0.16, 0.20),
        bg_c: (0.008, 0.025),
        accent_l: (0.70, 0.80),
        accent_c: (0.14, 0.20),
        card_dl: (0.05, 0.08),
    },
    // Jewel: strongly tinted deep background.
    Style {
        bg_l: (0.21, 0.28),
        bg_c: (0.05, 0.09),
        accent_l: (0.78, 0.86),
        accent_c: (0.10, 0.16),
        card_dl: (0.05, 0.08),
    },
    // Pastel night: soft dusk base, pastel accent.
    Style {
        bg_l: (0.24, 0.30),
        bg_c: (0.02, 0.045),
        accent_l: (0.82, 0.89),
        accent_c: (0.06, 0.10),
        card_dl: (0.05, 0.07),
    },
    // Earthy: muted base, muted accent.
    Style {
        bg_l: (0.20, 0.26),
        bg_c: (0.02, 0.04),
        accent_l: (0.70, 0.78),
        accent_c: (0.07, 0.11),
        card_dl: (0.05, 0.08),
    },
    // Neon: very dark base, electric accent.
    Style {
        bg_l: (0.09, 0.13),
        bg_c: (0.0, 0.02),
        accent_l: (0.80, 0.88),
        accent_c: (0.18, 0.27),
        card_dl: (0.06, 0.09),
    },
    // Monochrome tinted: accent shares the background hue.
    Style {
        bg_l: (0.19, 0.25),
        bg_c: (0.03, 0.06),
        accent_l: (0.80, 0.88),
        accent_c: (0.05, 0.09),
        card_dl: (0.05, 0.08),
    },
];

/// Light archetypes: paper, pastel, crisp white and sand.
const LIGHT_STYLES: [Style; 4] = [
    // Paper: warm off-white, confident accent.
    Style {
        bg_l: (0.95, 0.975),
        bg_c: (0.008, 0.02),
        accent_l: (0.50, 0.60),
        accent_c: (0.12, 0.18),
        card_dl: (-0.05, -0.035),
    },
    // Pastel: tinted light base.
    Style {
        bg_l: (0.91, 0.95),
        bg_c: (0.03, 0.055),
        accent_l: (0.52, 0.60),
        accent_c: (0.12, 0.17),
        card_dl: (-0.06, -0.04),
    },
    // Crisp: near-white, vivid accent.
    Style {
        bg_l: (0.975, 0.99),
        bg_c: (0.0, 0.008),
        accent_l: (0.52, 0.60),
        accent_c: (0.18, 0.24),
        card_dl: (-0.045, -0.03),
    },
    // Sand: muted light base, muted accent.
    Style {
        bg_l: (0.88, 0.92),
        bg_c: (0.02, 0.035),
        accent_l: (0.46, 0.55),
        accent_c: (0.06, 0.10),
        card_dl: (-0.06, -0.04),
    },
];

/// Index of the monochrome dark style (background hue = accent hue).
const MONO_STYLE: usize = 5;

/// Last style index (+1, 0 = none) and accent hue, to avoid near-repeats.
static LAST_STYLE: AtomicU64 = AtomicU64::new(0);
static LAST_HUE_BITS: AtomicU64 = AtomicU64::new(u64::MAX);

fn pick_style(rng: &mut Rng, count: usize, offset: u64) -> usize {
    if count <= 1 {
        return 0;
    }
    let last = LAST_STYLE.load(Ordering::Relaxed);
    let mut idx = rng.index(count);
    if last == offset + idx as u64 + 1 {
        idx = (idx + 1 + rng.index(count - 1)) % count;
    }
    LAST_STYLE.store(offset + idx as u64 + 1, Ordering::Relaxed);
    idx
}

fn pick_accent_hue(rng: &mut Rng) -> f32 {
    let last = LAST_HUE_BITS.load(Ordering::Relaxed);
    let mut hue = rng.range_f32(0.0, 360.0);
    if last != u64::MAX {
        let last_hue = f32::from_bits(last as u32);
        // Keep consecutive themes at least 60° apart.
        if hue_distance(hue, last_hue) < 60.0 {
            hue = (last_hue + rng.range_f32(60.0, 300.0)).rem_euclid(360.0);
        }
    }
    LAST_HUE_BITS.store(u64::from(hue.to_bits()), Ordering::Relaxed);
    hue
}

fn range(rng: &mut Rng, (lo, hi): (f32, f32)) -> f32 {
    rng.range_f32(lo, hi)
}

fn pick_theme_name(rng: &mut Rng, accent_hue: f32, is_dark: bool) -> String {
    let hue_word = match ((accent_hue % 360.0) + 360.0) % 360.0 {
        h if h < 20.0 || h >= 340.0 => ["Yakut", "Mercan", "Kızıl", "Nar"][rng.index(4)],
        h if h < 45.0 => ["Kehribar", "Bakır", "Şeftali", "Gün Batımı"][rng.index(4)],
        h if h < 75.0 => ["Altın", "Bal", "Güneş", "Sarı"][rng.index(4)],
        h if h < 150.0 => ["Zümrüt", "Orman", "Yeşim", "Nane"][rng.index(4)],
        h if h < 195.0 => ["Turkuaz", "Buzul", "Okyanus", "Lagün"][rng.index(4)],
        h if h < 250.0 => ["Safir", "Kobalt", "Kuzey", "Gece Mavisi"][rng.index(4)],
        h if h < 295.0 => ["Lavanta", "Mor", "Ametist", "Kozmos"][rng.index(4)],
        _ => ["Gül", "Fuşya", "Kiraz", "Neon Pembe"][rng.index(4)],
    };

    let mood_word = if is_dark {
        [
            "Gecesi",
            "Gölgesi",
            "Rüyası",
            "Vakti",
            "Derinliği",
            "Işıltısı",
        ][rng.index(6)]
    } else {
        ["Sabahı", "Şafağı", "Esintisi", "Bulutu", "Işığı", "Sisi"][rng.index(6)]
    };

    format!("{hue_word} {mood_word}")
}

/// Generates a varied, harmonious and readable random custom theme.
///
/// Each call picks a visual archetype (e.g. midnight, jewel, pastel, neon,
/// paper) and a color-harmony scheme in perceptual OKLCH space, so themes
/// differ in depth, tint and accent intensity rather than only in hue.
/// Consecutive calls avoid repeating the same archetype or a similar hue.
pub fn generate_random_custom_theme(prefer_dark: Option<bool>) -> CustomThemeSpec {
    let dark = prefer_dark.unwrap_or_else(|| Rng::from_entropy().next_f32() < 0.7);
    let appearance = if dark {
        ThemeAppearance::Dark
    } else {
        ThemeAppearance::Light
    };
    generate_random_custom_theme_for(appearance, None).0
}

/// Like [`generate_random_custom_theme`], for an explicit appearance mode and
/// an optional harmony scheme. With `harmony: None` a scheme is chosen
/// randomly. Returns the theme together with the scheme actually used, so the
/// editor can show it.
pub fn generate_random_custom_theme_for(
    appearance: ThemeAppearance,
    harmony: Option<ThemeHarmony>,
) -> (CustomThemeSpec, ThemeHarmony) {
    let mut rng = Rng::from_entropy();
    let is_dark = appearance != ThemeAppearance::Light;
    let is_amoled = appearance == ThemeAppearance::Amoled;

    let (mut style_idx, mut style) = if is_dark {
        let i = pick_style(&mut rng, DARK_STYLES.len(), 0);
        (i, DARK_STYLES[i % DARK_STYLES.len()])
    } else {
        let i = pick_style(&mut rng, LIGHT_STYLES.len(), 100);
        (i + 100, LIGHT_STYLES[i % LIGHT_STYLES.len()])
    };
    // The monochrome archetype only fits the monochrome scheme.
    if style_idx == MONO_STYLE && harmony.is_some_and(|h| h != ThemeHarmony::Monochrome) {
        style_idx = 0;
        style = DARK_STYLES[0];
    }
    let harmony = match harmony {
        Some(h) => h,
        None if style_idx == MONO_STYLE => ThemeHarmony::Monochrome,
        // Weighted: contrasting schemes are more common than mono/neutral,
        // since the monochrome archetype already yields mono themes.
        None => [
            ThemeHarmony::Monochrome,
            ThemeHarmony::Analogous,
            ThemeHarmony::Analogous,
            ThemeHarmony::Complementary,
            ThemeHarmony::Complementary,
            ThemeHarmony::Split,
            ThemeHarmony::Split,
            ThemeHarmony::Neutral,
        ][rng.index(8)],
    };

    let accent_hue = pick_accent_hue(&mut rng);
    let sign = |rng: &mut Rng| if rng.next_f32() < 0.5 { 1.0 } else { -1.0 };
    let offset = match harmony {
        ThemeHarmony::Monochrome | ThemeHarmony::Neutral => 0.0,
        ThemeHarmony::Analogous => rng.range_f32(25.0, 50.0) * sign(&mut rng),
        ThemeHarmony::Complementary => rng.range_f32(160.0, 200.0),
        ThemeHarmony::Split => rng.range_f32(140.0, 160.0) * sign(&mut rng),
    };
    let bg_hue = (accent_hue + offset).rem_euclid(360.0);
    match harmony {
        ThemeHarmony::Neutral => style.bg_c = (0.0, 0.006),
        // Hue relationships need a visibly tinted background to be noticed.
        ThemeHarmony::Analogous | ThemeHarmony::Complementary | ThemeHarmony::Split => {
            style.bg_c = (style.bg_c.0.max(0.03), style.bg_c.1.max(0.05));
        }
        ThemeHarmony::Monochrome => {}
    }

    let bg = Oklch {
        l: range(&mut rng, style.bg_l),
        c: range(&mut rng, style.bg_c),
        h: bg_hue,
    };
    let bg = if is_amoled {
        Oklch {
            l: 0.0,
            c: 0.0,
            h: bg_hue,
        }
    } else {
        bg
    };
    let card = if is_amoled {
        // OLED: pure black base, cards carry the (subtle) tint.
        Oklch {
            l: rng.range_f32(0.15, 0.21),
            c: if harmony == ThemeHarmony::Neutral {
                0.004
            } else {
                rng.range_f32(0.015, 0.05)
            },
            h: bg_hue,
        }
    } else {
        Oklch {
            l: (bg.l + range(&mut rng, style.card_dl)).clamp(0.05, 0.99),
            c: bg.c * rng.range_f32(1.0, 1.25),
            h: bg_hue,
        }
    };
    let mut accent = Oklch {
        l: range(&mut rng, style.accent_l),
        c: range(&mut rng, style.accent_c),
        h: accent_hue,
    };
    let text = if is_dark {
        Oklch {
            l: rng.range_f32(0.93, 0.97),
            c: rng.range_f32(0.0, 0.02),
            h: bg_hue,
        }
    } else {
        Oklch {
            l: rng.range_f32(0.20, 0.26),
            c: rng.range_f32(0.015, 0.04),
            h: bg_hue,
        }
    };

    let bg_argb = oklch_to_argb(bg);
    let card_argb = oklch_to_argb(card);
    // Readability: the accent must stand out from both background and cards.
    let step = if is_dark { 0.02 } else { -0.02 };
    let mut accent_argb = oklch_to_argb(accent);
    for _ in 0..20 {
        if contrast(accent_argb, bg_argb) >= 3.0 && contrast(accent_argb, card_argb) >= 2.4 {
            break;
        }
        accent.l = (accent.l + step).clamp(0.0, 1.0);
        accent_argb = oklch_to_argb(accent);
    }
    let mut text_argb = oklch_to_argb(text);
    if contrast(text_argb, bg_argb) < 7.0 || contrast(text_argb, card_argb) < 4.5 {
        text_argb = if is_dark { 0xFFF8_F8F8 } else { 0xFF14_1418 };
    }

    let id_suffix = format!("{:08x}", (rng.next_u64() & 0xFFFF_FFFF) as u32);
    let spec = CustomThemeSpec {
        id: format!("custom.{id_suffix}"),
        name: pick_theme_name(&mut rng, argb_to_hsl(accent_argb).0, is_dark),
        background_hex: argb_to_hex(bg_argb),
        card_hex: argb_to_hex(card_argb),
        accent_hex: argb_to_hex(accent_argb),
        text_hex: argb_to_hex(text_argb),
    };
    (spec, harmony)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn hex_luminance(hex: &str) -> f32 {
        let h = hex.trim_start_matches('#');
        let r = u8::from_str_radix(&h[0..2], 16).unwrap() as f32 / 255.0;
        let g = u8::from_str_radix(&h[2..4], 16).unwrap() as f32 / 255.0;
        let b = u8::from_str_radix(&h[4..6], 16).unwrap() as f32 / 255.0;
        0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    #[test]
    fn generates_valid_dark_and_light_themes() {
        for _ in 0..20 {
            let dark = generate_random_custom_theme(Some(true));
            assert!(dark.background_hex.starts_with('#') && dark.background_hex.len() == 7);
            assert!(hex_luminance(&dark.background_hex) < 0.25);
            assert!(hex_luminance(&dark.text_hex) > 0.80);

            let light = generate_random_custom_theme(Some(false));
            assert!(light.background_hex.starts_with('#') && light.background_hex.len() == 7);
            assert!(hex_luminance(&light.background_hex) > 0.75);
            assert!(hex_luminance(&light.text_hex) < 0.25);
        }
    }

    #[test]
    fn themes_vary_in_depth_not_only_hue() {
        use crate::artwork_color::argb_to_oklch;
        let parse =
            |hex: &str| 0xFF00_0000 | u32::from_str_radix(hex.trim_start_matches('#'), 16).unwrap();
        let bg_l: Vec<f32> = (0..40)
            .map(|_| {
                argb_to_oklch(parse(
                    &generate_random_custom_theme(Some(true)).background_hex,
                ))
                .l
            })
            .collect();
        let min = bg_l.iter().copied().fold(f32::MAX, f32::min);
        let max = bg_l.iter().copied().fold(f32::MIN, f32::max);
        assert!(
            max - min > 0.10,
            "dark background lightness spread {min}..{max}"
        );
    }

    #[test]
    fn accent_and_text_stay_readable() {
        let parse =
            |hex: &str| 0xFF00_0000 | u32::from_str_radix(hex.trim_start_matches('#'), 16).unwrap();
        for dark in [true, false] {
            for _ in 0..60 {
                let t = generate_random_custom_theme(Some(dark));
                let bg = parse(&t.background_hex);
                assert!(contrast(parse(&t.text_hex), bg) >= 7.0, "{t:?}");
                assert!(contrast(parse(&t.accent_hex), bg) >= 3.0, "{t:?}");
            }
        }
    }

    #[test]
    fn requested_harmony_is_respected() {
        use crate::artwork_color::argb_to_oklch;
        let parse =
            |hex: &str| 0xFF00_0000 | u32::from_str_radix(hex.trim_start_matches('#'), 16).unwrap();
        for _ in 0..30 {
            let (t, h) = generate_random_custom_theme_for(
                ThemeAppearance::Dark,
                Some(ThemeHarmony::Complementary),
            );
            assert_eq!(h, ThemeHarmony::Complementary);
            let bg = argb_to_oklch(parse(&t.background_hex));
            let accent = argb_to_oklch(parse(&t.accent_hex));
            if bg.c > 0.02 {
                assert!(hue_distance(bg.h, accent.h) > 120.0, "{t:?}");
            }
            let (n, _) = generate_random_custom_theme_for(
                ThemeAppearance::Light,
                Some(ThemeHarmony::Neutral),
            );
            assert!(argb_to_oklch(parse(&n.background_hex)).c < 0.012, "{n:?}");
        }
    }

    #[test]
    fn amoled_theme_has_black_background_and_readable_colors() {
        let parse =
            |hex: &str| 0xFF00_0000 | u32::from_str_radix(hex.trim_start_matches('#'), 16).unwrap();
        for _ in 0..30 {
            let (t, _) = generate_random_custom_theme_for(ThemeAppearance::Amoled, None);
            assert_eq!(t.background_hex, "#000000");
            assert!(
                contrast(parse(&t.text_hex), parse(&t.card_hex)) >= 4.5,
                "{t:?}"
            );
            assert!(contrast(parse(&t.accent_hex), 0xFF00_0000) >= 3.0, "{t:?}");
        }
    }

    #[test]
    fn consecutive_calls_produce_different_themes() {
        let a = generate_random_custom_theme(Some(true));
        let b = generate_random_custom_theme(Some(true));
        assert_ne!(a.accent_hex, b.accent_hex);
    }
}
