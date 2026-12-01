//! Artwork-driven color extraction and shared ARGB/HSL color math.
//!
//! Turns a small downsampled artwork bitmap into the dominant, accent and
//! background colors used by the Now Playing / playlist glass theme and the
//! mini player. Mapping uses soft range remapping instead of hard clamps so
//! that different covers keep visibly different saturation and lightness
//! instead of collapsing into a handful of look-alike palettes.

/// Colors derived from a single artwork image (opaque ARGB).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ArtworkColors {
    pub dominant_argb: u32,
    pub accent_argb: u32,
    pub background_top_argb: u32,
    pub background_bottom_argb: u32,
}

/// Neutral palette used when the input cannot be analysed.
pub const FALLBACK_ARTWORK_COLORS: ArtworkColors = ArtworkColors {
    dominant_argb: 0xFF12_1212,
    accent_argb: 0xFFE0_E0E0,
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

/// A merged color cluster from the quantized histogram.
#[derive(Debug, Clone, Copy)]
struct Cluster {
    r: f64,
    g: f64,
    b: f64,
    count: u64,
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

    fn distance_sq(&self, other: &Cluster) -> f32 {
        let (ar, ag, ab) = self.mean();
        let (br, bg, bb) = other.mean();
        let (dr, dg, db) = (ar - br, ag - bg, ab - bb);
        dr * dr + dg * dg + db * db
    }

    fn absorb(&mut self, other: &Cluster) {
        self.r += other.r;
        self.g += other.g;
        self.b += other.b;
        self.count += other.count;
    }
}

/// Analysed candidate color with HSL and population share.
#[derive(Debug, Clone, Copy)]
struct Swatch {
    argb: u32,
    h: f32,
    s: f32,
    l: f32,
    share: f32,
}

impl Swatch {
    /// Perceived colorfulness: saturation weighted by distance from black/white.
    fn chroma(&self) -> f32 {
        self.s * (1.0 - (2.0 * self.l - 1.0).abs())
    }

    /// Accent suitability: colorful and reasonably present in the artwork.
    fn accent_score(&self) -> f32 {
        self.share.sqrt() * (0.04 + self.chroma())
    }
}

const HISTOGRAM_BINS: usize = 4096;
const MAX_CLUSTERS: usize = 16;
/// Squared RGB distance (0..255 scale) under which histogram bins are merged.
const MERGE_DISTANCE_SQ: f32 = 28.0 * 28.0;
const COLORFUL_SATURATION: f32 = 0.12;

fn quantize(pixels: &[u32]) -> Vec<Cluster> {
    let mut bins = vec![
        Cluster {
            r: 0.0,
            g: 0.0,
            b: 0.0,
            count: 0
        };
        HISTOGRAM_BINS
    ];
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
    occupied.sort_unstable_by_key(|c| std::cmp::Reverse(c.count));

    let mut clusters: Vec<Cluster> = Vec::new();
    for bin in occupied {
        let nearest = clusters
            .iter_mut()
            .map(|c| (c.distance_sq(&bin), c))
            .min_by(|a, b| a.0.total_cmp(&b.0));
        match nearest {
            Some((dist, cluster)) if dist < MERGE_DISTANCE_SQ => cluster.absorb(&bin),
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
        if let Some(target) = clusters.iter_mut().min_by(|a, b| {
            a.distance_sq(&smallest)
                .total_cmp(&b.distance_sq(&smallest))
        }) {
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
            let (h, s, l) = rgb_to_hsl(r / 255.0, g / 255.0, b / 255.0);
            Swatch {
                argb,
                h,
                s,
                l,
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
            sum += argb_to_hsl(px).2;
            n += 1.0;
        }
    }
    n > 0.0 && sum / n < 0.12
}

/// Gently warms dark yellow/olive hues (which read as "mud" on dark UI)
/// without snapping every yellow to the same fixed color.
fn soften_mud(hue: f32, source_lightness: f32, max_shift: f32) -> f32 {
    if (45.0..=72.0).contains(&hue) && source_lightness < 0.5 {
        let strength = 1.0 - source_lightness / 0.5;
        hue - max_shift * strength
    } else {
        hue
    }
}

/// Extracts dominant, accent and background colors from ARGB pixels.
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
    let Some(dominant) = swatches
        .iter()
        .copied()
        .max_by(|a, b| a.share.total_cmp(&b.share))
    else {
        return FALLBACK_ARTWORK_COLORS;
    };
    let accent = swatches
        .iter()
        .copied()
        .max_by(|a, b| a.accent_score().total_cmp(&b.accent_score()))
        .unwrap_or(dominant);
    let average_lightness: f32 = swatches.iter().map(|s| s.l * s.share).sum();
    let dark_edges = has_dark_edges(pixels, width, height);

    // Accent: soft remap preserves the cover's own saturation/lightness order.
    let accent_argb = if accent.s < 0.10 {
        hsl_to_argb(
            accent.h,
            accent.s.min(0.08),
            lerp_clamped(0.70, 0.90, average_lightness),
        )
    } else {
        let (sat_lo, sat_hi, light_lo, light_hi) = if calm_mode {
            (0.30, 0.68, 0.52, 0.72)
        } else {
            (0.45, 0.90, 0.50, 0.70)
        };
        let hue = soften_mud(accent.h, accent.l, 8.0);
        let mut light = lerp_clamped(light_lo, light_hi, accent.l);
        if hue != accent.h {
            light = light.max(0.58);
        }
        hsl_to_argb(
            hue,
            lerp_clamped(sat_lo, sat_hi, unit(accent.s, 0.10, 1.0)),
            light,
        )
    };

    // Background: hue from the dominant area (fallback: accent) so it carries
    // information independent from the accent.
    let bg_source = if dominant.s >= COLORFUL_SATURATION {
        dominant
    } else {
        accent
    };
    // Second artwork hue for the bottom fade: must differ from the background
    // source hue, otherwise the gradient collapses into a single tone.
    let secondary = swatches
        .iter()
        .copied()
        .filter(|s| s.s >= COLORFUL_SATURATION && hue_distance(s.h, bg_source.h) >= 25.0)
        .max_by(|a, b| a.accent_score().total_cmp(&b.accent_score()));
    let (bg_light_hi, bg_sat_hi) = if calm_mode {
        (0.20, 0.46)
    } else {
        (0.24, 0.60)
    };
    let mut top_light = lerp_clamped(0.09, bg_light_hi, dominant.l);
    if dark_edges {
        top_light = (top_light * 0.85).max(0.08);
    }
    let (top_hue, top_sat) = if bg_source.s >= COLORFUL_SATURATION {
        (
            soften_mud(bg_source.h, bg_source.l, 6.0),
            lerp_clamped(0.12, bg_sat_hi, unit(bg_source.s, COLORFUL_SATURATION, 1.0)),
        )
    } else {
        (bg_source.h, bg_source.s.min(0.06))
    };
    let background_top_argb = hsl_to_argb(top_hue, top_sat, top_light);

    // Bottom: deeper tone drifting toward a second artwork hue (two-color fade).
    let bottom_hue = match secondary {
        Some(sec) if top_sat >= COLORFUL_SATURATION => lerp_hue(top_hue, sec.h, 0.35),
        _ => top_hue,
    };
    let bottom_light = (top_light * 0.55).clamp(0.06, 0.12);
    let background_bottom_argb = hsl_to_argb(bottom_hue, top_sat * 0.9, bottom_light);

    ArtworkColors {
        dominant_argb: dominant.argb,
        accent_argb,
        background_top_argb,
        background_bottom_argb,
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
    fn saturation_order_is_preserved() {
        let vivid = extract(&solid(0xFF00_A0FF));
        let muted = extract(&solid(0xFF5A_7C99));
        assert!(argb_to_hsl(vivid.accent_argb).1 > argb_to_hsl(muted.accent_argb).1);
    }

    #[test]
    fn greys_differ_by_lightness() {
        let light = extract(&solid(0xFFD0_D0D0));
        let dark = extract(&solid(0xFF30_3030));
        assert_ne!(light.background_top_argb, dark.background_top_argb);
        assert!(argb_to_hsl(light.background_top_argb).1 <= 0.06);
    }

    #[test]
    fn backgrounds_stay_dark_and_accent_vivid() {
        for c in [0xFFE5_3935, 0xFF1A_2350, 0xFFF5_D400, 0xFFFF_FFFF] {
            let colors = extract(&solid(c));
            assert!(argb_to_hsl(colors.background_top_argb).2 <= 0.25);
            assert!(argb_to_hsl(colors.background_bottom_argb).2 <= 0.12);
            assert!(argb_to_hsl(colors.accent_argb).2 >= 0.50);
        }
    }

    #[test]
    fn second_hue_tints_bottom_background() {
        let colors = extract(&two_tone(0xFF14_3D2E, 0xFFE0_7A30));
        let top_h = argb_to_hsl(colors.background_top_argb).0;
        let bottom_h = argb_to_hsl(colors.background_bottom_argb).0;
        assert!(hue_distance(top_h, bottom_h) > 5.0);
    }
}
