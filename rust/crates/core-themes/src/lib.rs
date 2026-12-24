//! JSON theme models, validation, and registry for PlasmaWave.
//!
//! Themes define design tokens (colors, shapes, typography, spacing, motion)
//! and never execute arbitrary code. Themes are validated against a schema
//! version and fallback cleanly to Breeze Dark if invalid.

mod ambient;
mod artwork_color;
mod component_colors;
mod flow_wheel;
mod generator;
mod harmony;
mod manifest;
mod registry;

pub use ambient::{
    ambient_palette, ambient_scene, AmbientCloudLayer, AmbientDotGrid, AmbientMeteor,
    AmbientPalette, AmbientRays, AmbientScene, AmbientShape, AmbientSprite, AmbientStaff,
    AmbientTone, AMBIENT_WRAP_MARGIN,
};
pub use artwork_color::{
    argb_to_hsl, argb_to_oklch, blend_argb, extract_artwork_colors, hsl_to_argb, hue_distance,
    lerp_clamped, oklch_to_argb, ArtworkColors, Oklch, FALLBACK_ARTWORK_COLORS,
};
pub use component_colors::{
    component_colors, ensure_contrast, mini_player_colors, ComponentColors, MiniPlayerColors,
    MIN_ICON_CONTRAST, MIN_TEXT_CONTRAST,
};
pub use flow_wheel::{flow_wheel_colors, FlowWheelColors};
pub use generator::{
    contrast_ratio, generate_random_custom_theme, generate_random_custom_theme_for,
    relative_luminance,
};
pub use harmony::{
    argb_to_hex, argb_to_hsv, derive_theme_surfaces, hsv_to_argb, ThemeAppearance, ThemeHarmony,
    ThemeSurfaces,
};

pub use manifest::{
    truncate_utf8_bytes, ColorTokens, CustomThemeSpec, ElevationTokens, MotionTokens, ShapeTokens,
    SpacingTokens, ThemeManifest, TypographyTokens, ALBUM_THEME_ID_PREFIX, CURRENT_SCHEMA_VERSION,
};
pub use registry::{ThemeRegistry, DEFAULT_THEME_ID};
