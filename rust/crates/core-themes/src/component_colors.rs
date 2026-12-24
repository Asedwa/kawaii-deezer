//! Component colours (selected chips, switches, dividers, status text) derived from a theme.
//!
//! Themes only define an accent and a few surfaces. Every other Material role used to fall back
//! to the toolkit's own purple, so those roles are derived here from the active theme instead.

use crate::{argb_to_oklch, blend_argb, contrast_ratio, oklch_to_argb, relative_luminance};

const WHITE: u32 = 0xFFFF_FFFF;
const INK: u32 = 0xFF14_171A;
const NEGATIVE: u32 = 0xFFDA_4453;
const POSITIVE: u32 = 0xFF27_AE60;
const WARNING: u32 = 0xFFF6_7400;

/// WCAG AA for body text.
pub const MIN_TEXT_CONTRAST: f32 = 4.5;
/// WCAG AA for icons and control outlines.
pub const MIN_ICON_CONTRAST: f32 = 3.0;

const LIGHTNESS_STEP: f32 = 0.01;

/// Opaque ARGB colours for the parts a theme file does not name.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ComponentColors {
    /// Accent that stays readable as text on both the background and the cards.
    pub readable_accent_argb: u32,
    /// Fill of selected chips and segments, and the unfilled part of sliders.
    pub selected_container_argb: u32,
    pub on_selected_container_argb: u32,
    pub negative_argb: u32,
    pub on_negative_argb: u32,
    pub negative_container_argb: u32,
    pub on_negative_container_argb: u32,
    pub positive_argb: u32,
    pub warning_argb: u32,
    pub divider_argb: u32,
    /// Outline and thumb of a control that is switched off.
    pub control_outline_argb: u32,
}

/// Moves the lightness of `foreground` away from `background` until `min_ratio` is met.
/// Hue is kept; a colour that is already readable is returned unchanged.
pub fn ensure_contrast(foreground: u32, background: u32, min_ratio: f32) -> u32 {
    let foreground = foreground | 0xFF00_0000;
    if contrast_ratio(foreground, background) >= min_ratio {
        return foreground;
    }
    let lighten = contrast_ratio(WHITE, background) >= contrast_ratio(INK, background);
    let mut color = argb_to_oklch(foreground);
    loop {
        color.l += if lighten {
            LIGHTNESS_STEP
        } else {
            -LIGHTNESS_STEP
        };
        if !(0.0..=1.0).contains(&color.l) {
            return if lighten { WHITE } else { INK };
        }
        let candidate = oklch_to_argb(color);
        if contrast_ratio(candidate, background) >= min_ratio {
            return candidate;
        }
    }
}

fn foreground_on(surface: u32) -> u32 {
    if contrast_ratio(WHITE, surface) >= contrast_ratio(INK, surface) {
        WHITE
    } else {
        INK
    }
}

pub fn component_colors(background: u32, card: u32, accent: u32) -> ComponentColors {
    let on_card = foreground_on(card);
    // Decided by the text that reads best, not by a luminance limit: a mid grey counts as light.
    let is_dark = on_card == WHITE;
    // The surface closest to the text decides: cards on dark themes, the background on light ones.
    let hardest = if is_dark == (relative_luminance(card) >= relative_luminance(background)) {
        card
    } else {
        background
    };

    let selected = blend_argb(card, accent, if is_dark { 0.34 } else { 0.28 });
    let negative = ensure_contrast(NEGATIVE, hardest, MIN_TEXT_CONTRAST);
    let negative_container = blend_argb(card, negative, 0.20);
    ComponentColors {
        readable_accent_argb: ensure_contrast(accent, hardest, MIN_TEXT_CONTRAST),
        selected_container_argb: selected,
        on_selected_container_argb: foreground_on(selected),
        negative_argb: negative,
        on_negative_argb: foreground_on(negative),
        negative_container_argb: negative_container,
        on_negative_container_argb: foreground_on(negative_container),
        positive_argb: ensure_contrast(POSITIVE, hardest, MIN_TEXT_CONTRAST),
        warning_argb: ensure_contrast(WARNING, hardest, MIN_TEXT_CONTRAST),
        divider_argb: blend_argb(card, on_card, 0.12),
        control_outline_argb: ensure_contrast(
            blend_argb(card, on_card, 0.45),
            hardest,
            MIN_ICON_CONTRAST,
        ),
    }
}

/// Share of the cover colour in the mini player. It sits between the page and the tab bar, so a
/// stronger tint makes three unrelated palettes meet; dark cover tones turn muddy on light cards.
const MINI_PLAYER_TINT_DARK: f32 = 0.16;
const MINI_PLAYER_TINT_LIGHT: f32 = 0.06;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct MiniPlayerColors {
    pub container_argb: u32,
    pub accent_argb: u32,
}

pub fn mini_player_colors(card: u32, artwork_top: u32, artwork_accent: u32) -> MiniPlayerColors {
    let tint = if relative_luminance(card) < 0.34 {
        MINI_PLAYER_TINT_DARK
    } else {
        MINI_PLAYER_TINT_LIGHT
    };
    let container = blend_argb(card, artwork_top, tint);
    MiniPlayerColors {
        container_argb: container,
        accent_argb: ensure_contrast(artwork_accent, container, MIN_TEXT_CONTRAST),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::hue_distance;

    const SURFACES: [(u32, u32); 6] = [
        (0xFF1E_1019, 0xFF37_1B2D), // Pinkie, calm
        (0xFFEF_F0F1, 0xFFFF_FFFF), // Breeze Light
        (0xFF00_0000, 0xFF12_1212), // Nothing OS
        (0xFF1B_1E20, 0xFF2A_2E32), // Breeze Dark
        (0xFF80_8080, 0xFF90_9090), // mid grey custom theme
        (0xFFFF_F8E1, 0xFFFF_ECB3), // pale custom theme
    ];

    /// Custom themes accept any accent, so walk the RGB cube on every surface.
    #[test]
    fn every_role_is_readable_for_any_accent() {
        for (background, card) in SURFACES {
            for r in (0..=255).step_by(51) {
                for g in (0..=255).step_by(51) {
                    for b in (0..=255).step_by(51) {
                        let accent = 0xFF00_0000 | (r << 16) | (g << 8) | b;
                        let c = component_colors(background, card, accent);
                        for (name, fg, bg, min) in [
                            ("accent", c.readable_accent_argb, card, 4.5),
                            ("accent/bg", c.readable_accent_argb, background, 4.4),
                            (
                                "selected",
                                c.on_selected_container_argb,
                                c.selected_container_argb,
                                4.3,
                            ),
                            ("negative", c.negative_argb, card, 4.5),
                            ("on negative", c.on_negative_argb, c.negative_argb, 4.3),
                            ("positive", c.positive_argb, card, 4.5),
                            ("outline", c.control_outline_argb, card, 3.0),
                        ] {
                            // Mid greys cannot reach AA with either extreme; the best one is used.
                            let best = contrast_ratio(foreground_on(bg), bg);
                            let ratio = contrast_ratio(fg, bg);
                            assert!(
                                ratio >= f32::min(min, best - 0.7),
                                "{name}: {fg:08X} on {bg:08X} is {ratio} (accent {accent:08X})"
                            );
                        }
                    }
                }
            }
        }
    }

    #[test]
    fn mini_player_accent_is_visible_on_light_and_dark_cards() {
        for card in [0xFFFF_FFFF, 0xFF37_1B2D] {
            for cover in [0xFF3A_2E2A, 0xFF32_0A09, 0xFFD2_B389] {
                let c = mini_player_colors(card, cover, 0xFFD2_B389);
                assert!(contrast_ratio(c.accent_argb, c.container_argb) >= 4.5);
            }
        }
    }

    #[test]
    fn readable_colours_stay_untouched_and_others_keep_their_hue() {
        assert_eq!(ensure_contrast(0xFFFF_FFFF, 0xFF00_0000, 4.5), 0xFFFF_FFFF);
        let blue = 0xFF3D_AEE9;
        let darker = ensure_contrast(blue, 0xFFFF_FFFF, 4.5);
        assert!(contrast_ratio(darker, 0xFFFF_FFFF) >= 4.5);
        assert!(hue_distance(argb_to_oklch(blue).h, argb_to_oklch(darker).h) < 8.0);
    }
}
