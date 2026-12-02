//! Artwork-driven color extraction and shared ARGB/HSL color math.
//!
//! Turns a small downsampled artwork bitmap into the dominant, accent and
//! background colors used by the Now Playing / playlist glass theme and the
//! mini player. Mapping uses soft range remapping instead of hard clamps so
//! that different covers keep visibly different saturation and lightness
//! instead of collapsing into a handful of look-alike palettes.
//!
//! Colorfulness and lightness are judged in OKLab/OKLCH (perceptual), not
//! HSL: HSL reports near-white/near-black pixels as highly "saturated",
//! which tinted pale covers brown.

/// Colors derived from a single artwork image (opaque ARGB).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ArtworkColors {
    pub dominant_argb: u32,
    pub accent_argb: u32,
    /// A second, distinct artwork color (falls back to the dominant color).
    pub secondary_argb: u32,
    pub background_top_argb: u32,
    pub background_bottom_argb: u32,
}

/// Neutral palette used when the input cannot be analysed.
pub const FALLBACK_ARTWORK_COLORS: ArtworkColors = ArtworkColors {
    dominant_argb: 0xFF12_1212,
    accent_argb: 0xFFE0_E0E0,
    secondary_argb: 0xFF80_8080,
    background_top_argb: 0xFF1F_1F1F,
    background_bottom_argb: 0xFF12_1212,
};

/// Linear interpolation with `t` clamped to `0.0..=1.0`.
pub fn lerp_clamped(from: f32, to: f32, t: f32) -> f32 {
    from + (to - from) * t.clamp(0.0, 1.0)
}

/// Normalizes `value` from `lo..=hi` into `0.0..=1.0`.
fn unit(value: f32, lo: f32, hi: f32) -> f32 {
    if hi - lo <= f32::EPSILON {
        return 0.0;
    }
    ((value - lo) / (hi - lo)).clamp(0.0, 1.0)
}

/// Blends two ARGB colors; the result is always opaque.
pub fn blend_argb(a: u32, b: u32, t: f32) -> u32 {
    let t = t.clamp(0.0, 1.0);
    let inv = 1.0 - t;
    let ar = ((a >> 16) & 0xFF) as f32;
    let ag = ((a >> 8) & 0xFF) as f32;
    let ab = (a & 0xFF) as f32;
    let br = ((b >> 16) & 0xFF) as f32;
    let bg = ((b >> 8) & 0xFF) as f32;
    let bb = (b & 0xFF) as f32;
    let r = (ar * inv + br * t).round().clamp(0.0, 255.0) as u32;
    let g = (ag * inv + bg * t).round().clamp(0.0, 255.0) as u32;
    let bl = (ab * inv + bb * t).round().clamp(0.0, 255.0) as u32;
    0xFF00_0000 | (r << 16) | (g << 8) | bl
}

fn rgb_to_hsl(r: f32, g: f32, b: f32) -> (f32, f32, f32) {
    let max = r.max(g).max(b);
    let min = r.min(g).min(b);
    let l = (max + min) * 0.5;
    let d = max - min;

    if d <= 1e-5 {
        return (0.0, 0.0, l);
    }

    let s = if l > 0.5 {
        d / (2.0 - max - min)
    } else {
        d / (max + min)
    };

    let mut h = if (max - r).abs() <= 1e-5 {
        (g - b) / d + if g < b { 6.0 } else { 0.0 }
    } else if (max - g).abs() <= 1e-5 {
        (b - r) / d + 2.0
    } else {
        (r - g) / d + 4.0
    };
    h *= 60.0;
    (h.rem_euclid(360.0), s.clamp(0.0, 1.0), l.clamp(0.0, 1.0))
}

/// Converts ARGB to `(hue 0..360, saturation 0..1, lightness 0..1)`.
pub fn argb_to_hsl(argb: u32) -> (f32, f32, f32) {
    let r = ((argb >> 16) & 0xFF) as f32 / 255.0;
    let g = ((argb >> 8) & 0xFF) as f32 / 255.0;
    let b = (argb & 0xFF) as f32 / 255.0;
    rgb_to_hsl(r, g, b)
}

fn hue_to_rgb(p: f32, q: f32, mut t: f32) -> f32 {
    t = t.rem_euclid(1.0);
    if t < 1.0 / 6.0 {
        p + (q - p) * 6.0 * t
    } else if t < 0.5 {
        q
    } else if t < 2.0 / 3.0 {
        p + (q - p) * (2.0 / 3.0 - t) * 6.0
    } else {
        p
    }
}

/// Converts HSL to an opaque ARGB color.
pub fn hsl_to_argb(h: f32, s: f32, l: f32) -> u32 {
    let h_norm = h.rem_euclid(360.0) / 360.0;
    let s = s.clamp(0.0, 1.0);
    let l = l.clamp(0.0, 1.0);

    let (r, g, b) = if s <= 1e-5 {
        (l, l, l)
    } else {
        let q = if l < 0.5 {
            l * (1.0 + s)
        } else {
            l + s - l * s
        };
        let p = 2.0 * l - q;
        (
            hue_to_rgb(p, q, h_norm + 1.0 / 3.0),
            hue_to_rgb(p, q, h_norm),
            hue_to_rgb(p, q, h_norm - 1.0 / 3.0),
        )
    };

    let ru = (r * 255.0).round().clamp(0.0, 255.0) as u32;
    let gu = (g * 255.0).round().clamp(0.0, 255.0) as u32;
    let bu = (b * 255.0).round().clamp(0.0, 255.0) as u32;
    0xFF00_0000 | (ru << 16) | (gu << 8) | bu
}

/// Shortest angular distance between two hues, in degrees (`0..=180`).
pub fn hue_distance(h1: f32, h2: f32) -> f32 {
    let diff = (h1 - h2).abs().rem_euclid(360.0);
    diff.min(360.0 - diff)
}

/// Interpolates along the shortest arc between two hues.
fn lerp_hue(from: f32, to: f32, t: f32) -> f32 {
    let delta = (to - from + 540.0).rem_euclid(360.0) - 180.0;
    (from + delta * t.clamp(0.0, 1.0)).rem_euclid(360.0)
}

/// Perceptual OKLCH color: lightness `l` (0..1), chroma `c` (0..~0.37) and
/// hue `h` in degrees.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Oklch {
    pub l: f32,
    pub c: f32,
    pub h: f32,
}

fn srgb_to_linear(c: f32) -> f32 {
    if c <= 0.040_45 {
        c / 12.92
    } else {
        ((c + 0.055) / 1.055).powf(2.4)
    }
}

fn linear_to_srgb(c: f32) -> f32 {
    if c <= 0.003_130_8 {
        c * 12.92
    } else {
        1.055 * c.powf(1.0 / 2.4) - 0.055
    }
}

fn linear_rgb_to_oklab(r: f32, g: f32, b: f32) -> (f32, f32, f32) {
    let l = 0.412_221_46 * r + 0.536_332_55 * g + 0.051_445_995 * b;
    let m = 0.211_903_5 * r + 0.680_699_5 * g + 0.107_396_96 * b;
    let s = 0.088_302_46 * r + 0.281_718_85 * g + 0.629_978_7 * b;
    let (l, m, s) = (l.cbrt(), m.cbrt(), s.cbrt());
    (
        0.210_454_26 * l + 0.793_617_8 * m - 0.004_072_047 * s,
        1.977_998_5 * l - 2.428_592_2 * m + 0.450_593_7 * s,
        0.025_904_037 * l + 0.782_771_77 * m - 0.808_675_77 * s,
    )
}

fn oklab_to_linear_rgb(l: f32, a: f32, b: f32) -> (f32, f32, f32) {
    let l_ = l + 0.396_337_78 * a + 0.215_803_76 * b;
    let m_ = l - 0.105_561_35 * a - 0.063_854_17 * b;
    let s_ = l - 0.089_484_18 * a - 1.291_485_5 * b;
    let (l3, m3, s3) = (l_ * l_ * l_, m_ * m_ * m_, s_ * s_ * s_);
    (
        4.076_741_7 * l3 - 3.307_711_6 * m3 + 0.230_969_94 * s3,
        -1.268_438 * l3 + 2.609_757_4 * m3 - 0.341_319_38 * s3,
        -0.004_196_086_3 * l3 - 0.703_418_6 * m3 + 1.707_614_7 * s3,
    )
}

fn srgb8_to_oklab(r: f32, g: f32, b: f32) -> (f32, f32, f32) {
    linear_rgb_to_oklab(
        srgb_to_linear(r / 255.0),
        srgb_to_linear(g / 255.0),
        srgb_to_linear(b / 255.0),
    )
}

fn oklab_to_oklch(l: f32, a: f32, b: f32) -> Oklch {
    Oklch {
        l,
        c: a.hypot(b),
        h: b.atan2(a).to_degrees().rem_euclid(360.0),
    }
}

/// Converts an ARGB color to OKLCH (alpha ignored).
pub fn argb_to_oklch(argb: u32) -> Oklch {
    let r = ((argb >> 16) & 0xFF) as f32;
    let g = ((argb >> 8) & 0xFF) as f32;
    let b = (argb & 0xFF) as f32;
    let (l, a, b) = srgb8_to_oklab(r, g, b);
    oklab_to_oklch(l, a, b)
}

fn oklch_to_linear(l: f32, c: f32, h: f32) -> (f32, f32, f32) {
    let rad = h.to_radians();
    oklab_to_linear_rgb(l, c * rad.cos(), c * rad.sin())
}

fn in_gamut((r, g, b): (f32, f32, f32)) -> bool {
    const EPS: f32 = 1e-4;
    [r, g, b].iter().all(|v| (-EPS..=1.0 + EPS).contains(v))
}

/// Converts OKLCH to opaque ARGB, reducing chroma (keeping lightness and
/// hue) until the color fits in sRGB.
pub fn oklch_to_argb(color: Oklch) -> u32 {
    let l = color.l.clamp(0.0, 1.0);
    let mut c = color.c.max(0.0);
    let h = color.h;
    if !in_gamut(oklch_to_linear(l, c, h)) {
        let (mut lo, mut hi) = (0.0_f32, c);
        for _ in 0..20 {
            let mid = (lo + hi) * 0.5;
            if in_gamut(oklch_to_linear(l, mid, h)) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        c = lo;
    }
    let (r, g, b) = oklch_to_linear(l, c, h);
    let enc = |v: f32| {
        (linear_to_srgb(v.clamp(0.0, 1.0)) * 255.0)
            .round()
            .clamp(0.0, 255.0) as u32
    };
    0xFF00_0000 | (enc(r) << 16) | (enc(g) << 8) | enc(b)
}

/// A merged color cluster from the quantized histogram.
#[derive(Debug, Clone, Copy)]
struct Cluster {
    r: f64,
    g: f64,
    b: f64,
    count: u64,
    /// OKLab of the mean color, refreshed whenever the cluster changes.
    lab: (f32, f32, f32),
}

impl Cluster {
    fn mean(&self) -> (f32, f32, f32) {
        if self.count == 0 {
            return (0.0, 0.0, 0.0);
        }
        let n = self.count as f64;
        (
            (self.r / n) as f32,
            (self.g / n) as f32,
            (self.b / n) as f32,
        )
    }

    fn refresh(&mut self) {
        let (r, g, b) = self.mean();
        self.lab = srgb8_to_oklab(r, g, b);
    }

    fn distance(&self, other: &Cluster) -> f32 {
        let (l1, a1, b1) = self.lab;
        let (l2, a2, b2) = other.lab;
        ((l1 - l2).powi(2) + (a1 - a2).powi(2) + (b1 - b2).powi(2)).sqrt()
    }

    fn absorb(&mut self, other: &Cluster) {
        self.r += other.r;
        self.g += other.g;
        self.b += other.b;
        self.count += other.count;
        self.refresh();
    }
}

/// Analysed candidate color with OKLCH and population share.
#[derive(Debug, Clone, Copy)]
struct Swatch {
    argb: u32,
    lch: Oklch,
    share: f32,
}

/// OKLCH chroma under which a color reads as neutral (white/grey/black).
const NEUTRAL_CHROMA: f32 = 0.025;

impl Swatch {
    fn colorful(&self) -> bool {
        self.lch.c >= NEUTRAL_CHROMA
    }

    /// Accent suitability: colorful, mid-lightness and present in the artwork.
    fn accent_score(&self) -> f32 {
        let lightness_weight = if (0.35..=0.92).contains(&self.lch.l) {
            1.0
        } else {
            0.45
        };
        // share^0.75: tiny high-chroma specks must not beat real color areas.
        self.share.powf(0.75) * self.lch.c * lightness_weight
    }

    /// Background-hue suitability: large colored areas win over small specks.
    fn area_score(&self) -> f32 {
        self.share * self.lch.c.min(0.12)
    }
}

const HISTOGRAM_BINS: usize = 4096;
const MAX_CLUSTERS: usize = 16;
/// OKLab distance under which histogram bins are merged into one cluster.
const MERGE_DISTANCE: f32 = 0.07;

fn quantize(pixels: &[u32]) -> Vec<Cluster> {
    let empty = Cluster {
        r: 0.0,
        g: 0.0,
        b: 0.0,
        count: 0,
        lab: (0.0, 0.0, 0.0),
    };
    let mut bins = vec![empty; HISTOGRAM_BINS];
    for &px in pixels {
        if (px >> 24) < 0x80 {
            continue;
        }
        let r = (px >> 16) & 0xFF;
        let g = (px >> 8) & 0xFF;
        let b = px & 0xFF;
        let idx = (((r >> 4) << 8) | ((g >> 4) << 4) | (b >> 4)) as usize;
        if let Some(bin) = bins.get_mut(idx) {
            bin.r += f64::from(r);
            bin.g += f64::from(g);
            bin.b += f64::from(b);
            bin.count += 1;
        }
    }

    let mut occupied: Vec<Cluster> = bins.into_iter().filter(|c| c.count > 0).collect();
    occupied.iter_mut().for_each(Cluster::refresh);
    occupied.sort_unstable_by_key(|c| std::cmp::Reverse(c.count));

    let mut clusters: Vec<Cluster> = Vec::new();
    for bin in occupied {
        let nearest = clusters
            .iter_mut()
            .map(|c| (c.distance(&bin), c))
            .min_by(|a, b| a.0.total_cmp(&b.0));
        match nearest {
            Some((dist, cluster)) if dist < MERGE_DISTANCE => cluster.absorb(&bin),
            _ => clusters.push(bin),
        }
    }
    clusters
}

/// Quantizes and, if more than [`MAX_CLUSTERS`] distinct colors remain,
/// folds the smallest clusters into their nearest neighbour.
fn quantize_bounded(pixels: &[u32]) -> Vec<Cluster> {
    let mut clusters = quantize(pixels);
    clusters.sort_unstable_by_key(|c| std::cmp::Reverse(c.count));
    while clusters.len() > MAX_CLUSTERS {
        let Some(smallest) = clusters.pop() else {
            break;
        };
        if let Some(target) = clusters
            .iter_mut()
            .min_by(|a, b| a.distance(&smallest).total_cmp(&b.distance(&smallest)))
        {
            target.absorb(&smallest);
        }
    }
    clusters
}

fn to_swatches(clusters: &[Cluster]) -> Vec<Swatch> {
    let total: u64 = clusters.iter().map(|c| c.count).sum();
    if total == 0 {
        return Vec::new();
    }
    clusters
        .iter()
        .map(|c| {
            let (r, g, b) = c.mean();
            let argb = 0xFF00_0000
                | ((r.round().clamp(0.0, 255.0) as u32) << 16)
                | ((g.round().clamp(0.0, 255.0) as u32) << 8)
                | (b.round().clamp(0.0, 255.0) as u32);
            let (l, a, b) = c.lab;
            Swatch {
                argb,
                lch: oklab_to_oklch(l, a, b),
                share: (c.count as f64 / total as f64) as f32,
            }
        })
        .collect()
}

fn has_dark_edges(pixels: &[u32], width: usize, height: usize) -> bool {
    let corners = [
        0,
        width.saturating_sub(1),
        width * height.saturating_sub(1),
        (width * height).saturating_sub(1),
    ];
    let mut sum = 0.0;
    let mut n = 0.0;
    for idx in corners {
        if let Some(&px) = pixels.get(idx) {
            if (px >> 24) < 0x80 {
                continue;
            }
            sum += argb_to_oklch(px).l;
            n += 1.0;
        }
    }
    n > 0.0 && sum / n < 0.24
}

fn best_by(swatches: &[Swatch], score: impl Fn(&Swatch) -> f32) -> Option<Swatch> {
    swatches
        .iter()
        .copied()
        .max_by(|a, b| score(a).total_cmp(&score(b)))
}

/// Extracts dominant, accent, secondary and background colors from ARGB pixels.
///
/// `pixels` must hold at least `width * height` entries (row-major). Invalid
/// input returns [`FALLBACK_ARTWORK_COLORS`]. `calm_mode` keeps colors softer.
pub fn extract_artwork_colors(
    pixels: &[u32],
    width: u32,
    height: u32,
    calm_mode: bool,
) -> ArtworkColors {
    let width = width as usize;
    let height = height as usize;
    let expected = width.saturating_mul(height);
    if expected == 0 || pixels.len() < expected {
        return FALLBACK_ARTWORK_COLORS;
    }
    let pixels = pixels.get(..expected).unwrap_or(pixels);

    let swatches = to_swatches(&quantize_bounded(pixels));
    let Some(dominant) = best_by(&swatches, |s| s.share) else {
        return FALLBACK_ARTWORK_COLORS;
    };
    let colorful: Vec<Swatch> = swatches.iter().copied().filter(Swatch::colorful).collect();
    // Hue of the largest colored area; pale/neutral pixels never set it.
    let area = best_by(&colorful, Swatch::area_score);
    // Accent favours hues that harmonise with the background area; a clashing
    // hue must be clearly more prominent to win.
    let accent = best_by(&colorful, |s| {
        let harmony = area.map_or(1.0, |a| {
            1.0 - 0.45 * unit(hue_distance(s.lch.h, a.lch.h), 40.0, 150.0)
        });
        s.accent_score() * harmony
    });
    let secondary = area.and_then(|area| {
        let distinct: Vec<Swatch> = colorful
            .iter()
            .copied()
            .filter(|s| hue_distance(s.lch.h, area.lch.h) >= 30.0)
            .collect();
        best_by(&distinct, Swatch::accent_score)
    });
    let average_lightness: f32 = swatches.iter().map(|s| s.lch.l * s.share).sum();
    let dark_edges = has_dark_edges(pixels, width, height);

    // Accent: keeps the cover's own hue and relative chroma (pastel stays
    // pastel, vivid stays vivid), lifted to a lightness readable on dark UI.
    let accent_lch = match accent {
        Some(a) => Oklch {
            l: lerp_clamped(0.70, 0.82, unit(a.lch.l, 0.30, 0.90)),
            c: (a.lch.c * 1.15).clamp(0.035, if calm_mode { 0.15 } else { 0.19 }),
            h: a.lch.h,
        },
        None => Oklch {
            l: lerp_clamped(0.78, 0.88, average_lightness),
            c: dominant.lch.c.min(0.012),
            h: dominant.lch.h,
        },
    };

    // Background: lightness follows the artwork's overall brightness, hue
    // and chroma follow its largest colored area.
    let mut top_l = lerp_clamped(0.25, 0.35, average_lightness);
    if dark_edges {
        top_l -= 0.03;
    }
    let top_lch = match area {
        Some(a) => {
            let max_c = if calm_mode { 0.075 } else { 0.10 };
            let mut c = (a.lch.c * 0.6).clamp(0.02, max_c);
            // Dark yellow/olive reads as mud: keep those backgrounds subtler.
            if (70.0..=115.0).contains(&a.lch.h) {
                c *= 0.75;
            }
            Oklch {
                l: top_l,
                c,
                h: a.lch.h,
            }
        }
        None => Oklch {
            l: top_l,
            c: dominant.lch.c.min(0.012),
            h: dominant.lch.h,
        },
    };

    // Bottom: deeper tone drifting toward a second artwork hue.
    let bottom_h = match secondary {
        Some(sec) if area.is_some() => lerp_hue(top_lch.h, sec.lch.h, 0.4),
        _ => top_lch.h,
    };
    let bottom_lch = Oklch {
        l: (top_lch.l - 0.10).max(0.15),
        c: top_lch.c * 0.85,
        h: bottom_h,
    };

    ArtworkColors {
        dominant_argb: dominant.argb,
        accent_argb: oklch_to_argb(accent_lch),
        secondary_argb: secondary.map_or(dominant.argb, |s| s.argb),
        background_top_argb: oklch_to_argb(top_lch),
        background_bottom_argb: oklch_to_argb(bottom_lch),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn solid(argb: u32) -> Vec<u32> {
        vec![argb; 16 * 16]
    }

    fn two_tone(main: u32, detail: u32) -> Vec<u32> {
        (0..16 * 16)
            .map(|i| if i % 16 < 11 { main } else { detail })
            .collect()
    }

    fn extract(pixels: &[u32]) -> ArtworkColors {
        extract_artwork_colors(pixels, 16, 16, true)
    }

    #[test]
    fn invalid_input_returns_fallback() {
        assert_eq!(
            extract_artwork_colors(&[], 0, 0, true),
            FALLBACK_ARTWORK_COLORS
        );
        assert_eq!(
            extract_artwork_colors(&[0xFF00_0000; 3], 4, 4, true),
            FALLBACK_ARTWORK_COLORS
        );
        assert_eq!(
            extract_artwork_colors(&[0x0000_0000; 16], 4, 4, true),
            FALLBACK_ARTWORK_COLORS
        );
    }

    #[test]
    fn oklch_roundtrip_is_stable() {
        for argb in [
            0xFFE5_3935,
            0xFF1A_2350,
            0xFFF5_D400,
            0xFF80_8080,
            0xFFFF_FFFF,
        ] {
            let back = oklch_to_argb(argb_to_oklch(argb));
            for shift in [16, 8, 0] {
                let a = (argb >> shift) & 0xFF;
                let b = (back >> shift) & 0xFF;
                assert!(a.abs_diff(b) <= 1, "{argb:08X} -> {back:08X}");
            }
        }
        // Out-of-gamut chroma is reduced instead of producing garbage.
        let clipped = argb_to_oklch(oklch_to_argb(Oklch {
            l: 0.3,
            c: 0.4,
            h: 140.0,
        }));
        assert!((clipped.l - 0.3).abs() < 0.01);
        assert!(clipped.c < 0.4);
    }

    #[test]
    fn distinct_covers_produce_distinct_palettes() {
        let covers = [
            solid(0xFFE5_3935),                 // vivid red
            solid(0xFFE8_B4C0),                 // pale pink
            solid(0xFF1A_2350),                 // deep navy
            solid(0xFFF5_D400),                 // bright yellow
            solid(0xFF8A_7A2A),                 // mustard / olive
            solid(0xFFC8_C8C8),                 // light grey
            solid(0xFF2A_2A2A),                 // dark grey
            two_tone(0xFF14_3D2E, 0xFFE0_7A30), // green with orange detail
        ];
        let results: Vec<ArtworkColors> = covers.iter().map(|c| extract(c)).collect();
        for (i, a) in results.iter().enumerate() {
            for b in results.iter().skip(i + 1) {
                assert_ne!(
                    (a.accent_argb, a.background_top_argb),
                    (b.accent_argb, b.background_top_argb)
                );
            }
        }
    }

    #[test]
    fn yellows_no_longer_collapse_to_one_accent() {
        let bright = extract(&solid(0xFFF5_D400));
        let mustard = extract(&solid(0xFF8A_7A2A));
        let olive = extract(&solid(0xFF6B_6B20));
        assert_ne!(bright.accent_argb, mustard.accent_argb);
        assert_ne!(mustard.accent_argb, olive.accent_argb);
    }

    #[test]
    fn chroma_order_is_preserved() {
        let vivid = extract(&solid(0xFF00_A0FF));
        let muted = extract(&solid(0xFF5A_7C99));
        assert!(argb_to_oklch(vivid.accent_argb).c > argb_to_oklch(muted.accent_argb).c);
    }

    #[test]
    fn greys_differ_by_lightness_and_stay_neutral() {
        let light = extract(&solid(0xFFD0_D0D0));
        let dark = extract(&solid(0xFF30_3030));
        assert_ne!(light.background_top_argb, dark.background_top_argb);
        assert!(argb_to_oklch(light.background_top_argb).c <= 0.015);
    }

    #[test]
    fn pale_cover_takes_hue_from_colored_area_not_from_white() {
        // Warm near-white cover with lavender details (e.g. a misty
        // illustration): the white must not tint the UI brown.
        let pixels: Vec<u32> = (0..16 * 16)
            .map(|i| {
                if i % 16 < 13 {
                    0xFFFE_FCF9
                } else {
                    0xFFB0_9AD0
                }
            })
            .collect();
        let colors = extract(&pixels);
        let lavender_h = argb_to_oklch(0xFFB0_9AD0).h;
        let top = argb_to_oklch(colors.background_top_argb);
        let accent = argb_to_oklch(colors.accent_argb);
        assert!(hue_distance(top.h, lavender_h) < 10.0, "top {top:?}");
        assert!(
            hue_distance(accent.h, lavender_h) < 10.0,
            "accent {accent:?}"
        );
    }

    #[test]
    fn backgrounds_stay_dark_and_accent_readable() {
        for c in [0xFFE5_3935, 0xFF1A_2350, 0xFFF5_D400, 0xFFFF_FFFF] {
            let colors = extract(&solid(c));
            assert!(argb_to_oklch(colors.background_top_argb).l <= 0.36);
            assert!(argb_to_oklch(colors.background_bottom_argb).l <= 0.26);
            assert!(argb_to_oklch(colors.accent_argb).l >= 0.69);
        }
    }

    #[test]
    fn second_hue_tints_bottom_background() {
        let colors = extract(&two_tone(0xFF14_3D2E, 0xFFE0_7A30));
        let top_h = argb_to_oklch(colors.background_top_argb).h;
        let bottom_h = argb_to_oklch(colors.background_bottom_argb).h;
        assert!(hue_distance(top_h, bottom_h) > 5.0);
    }
}
