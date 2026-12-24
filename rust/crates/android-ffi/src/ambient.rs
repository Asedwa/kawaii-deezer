//! UniFFI mirror of the shaped ambient background scenes in `core-themes`.

use core_themes::{
    AmbientCloudLayer, AmbientDotGrid, AmbientMeteor, AmbientPalette, AmbientRays, AmbientScene,
    AmbientShape, AmbientSprite, AmbientStaff, AmbientTone,
};

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiAmbientTone {
    Soft,
    Deep,
    Mid,
    Bright,
    Highlight,
}

impl From<AmbientTone> for FfiAmbientTone {
    fn from(value: AmbientTone) -> Self {
        match value {
            AmbientTone::Soft => Self::Soft,
            AmbientTone::Deep => Self::Deep,
            AmbientTone::Mid => Self::Mid,
            AmbientTone::Bright => Self::Bright,
            AmbientTone::Highlight => Self::Highlight,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiAmbientShape {
    Glow,
    Dot,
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

impl From<AmbientShape> for FfiAmbientShape {
    fn from(value: AmbientShape) -> Self {
        match value {
            AmbientShape::Glow => Self::Glow,
            AmbientShape::Dot => Self::Dot,
            AmbientShape::SoftDot => Self::SoftDot,
            AmbientShape::Heart => Self::Heart,
            AmbientShape::Star => Self::Star,
            AmbientShape::Sparkle => Self::Sparkle,
            AmbientShape::Petal => Self::Petal,
            AmbientShape::Bubble => Self::Bubble,
            AmbientShape::Note => Self::Note,
            AmbientShape::BeamedNotes => Self::BeamedNotes,
            AmbientShape::Crescent => Self::Crescent,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAmbientPalette {
    pub soft: u32,
    pub deep: u32,
    pub mid: u32,
    pub bright: u32,
    pub highlight: u32,
}

impl From<AmbientPalette> for FfiAmbientPalette {
    fn from(value: AmbientPalette) -> Self {
        Self {
            soft: value.soft,
            deep: value.deep,
            mid: value.mid,
            bright: value.bright,
            highlight: value.highlight,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAmbientSprite {
    pub shape: FfiAmbientShape,
    pub tone: FfiAmbientTone,
    pub x: f32,
    pub y: f32,
    pub offset_y: f32,
    pub size: f32,
    pub rotation_deg: f32,
    pub travel_x: i32,
    pub travel_y: i32,
    pub sway_x: f32,
    pub sway_y: f32,
    pub sway_cycles: i32,
    pub sway_phase: f32,
    pub hop: f32,
    pub hop_cycles: i32,
    pub spin_turns: i32,
    pub rock_deg: f32,
    pub flutter_cycles: i32,
    pub alpha: f32,
    pub twinkle: f32,
    pub twinkle_cycles: i32,
}

impl From<AmbientSprite> for FfiAmbientSprite {
    fn from(value: AmbientSprite) -> Self {
        Self {
            shape: value.shape.into(),
            tone: value.tone.into(),
            x: value.x,
            y: value.y,
            offset_y: value.offset_y,
            size: value.size,
            rotation_deg: value.rotation_deg,
            travel_x: value.travel_x,
            travel_y: value.travel_y,
            sway_x: value.sway_x,
            sway_y: value.sway_y,
            sway_cycles: value.sway_cycles,
            sway_phase: value.sway_phase,
            hop: value.hop,
            hop_cycles: value.hop_cycles,
            spin_turns: value.spin_turns,
            rock_deg: value.rock_deg,
            flutter_cycles: value.flutter_cycles,
            alpha: value.alpha,
            twinkle: value.twinkle,
            twinkle_cycles: value.twinkle_cycles,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAmbientRays {
    pub x: f32,
    pub y: f32,
    pub count: u32,
    pub slots_per_loop: i32,
    pub tone: FfiAmbientTone,
    pub alpha: f32,
}

impl From<AmbientRays> for FfiAmbientRays {
    fn from(value: AmbientRays) -> Self {
        Self {
            x: value.x,
            y: value.y,
            count: value.count,
            slots_per_loop: value.slots_per_loop,
            tone: value.tone.into(),
            alpha: value.alpha,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAmbientDotGrid {
    pub step: f32,
    pub radius: f32,
    pub tone: FfiAmbientTone,
    pub alpha: f32,
}

impl From<AmbientDotGrid> for FfiAmbientDotGrid {
    fn from(value: AmbientDotGrid) -> Self {
        Self {
            step: value.step,
            radius: value.radius,
            tone: value.tone.into(),
            alpha: value.alpha,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAmbientStaff {
    pub y: f32,
    pub amplitude: f32,
    pub waves: f32,
    pub cycles: i32,
    pub line_gap: f32,
    pub line_width: f32,
    pub tone: FfiAmbientTone,
    pub alpha: f32,
}

impl From<AmbientStaff> for FfiAmbientStaff {
    fn from(value: AmbientStaff) -> Self {
        Self {
            y: value.y,
            amplitude: value.amplitude,
            waves: value.waves,
            cycles: value.cycles,
            line_gap: value.line_gap,
            line_width: value.line_width,
            tone: value.tone.into(),
            alpha: value.alpha,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAmbientCloudLayer {
    pub y: f32,
    pub size: f32,
    pub spacing: f32,
    pub pattern: Vec<f32>,
    pub patterns_per_loop: i32,
    pub tone: FfiAmbientTone,
    pub background_mix: f32,
    pub alpha: f32,
}

impl From<AmbientCloudLayer> for FfiAmbientCloudLayer {
    fn from(value: AmbientCloudLayer) -> Self {
        Self {
            y: value.y,
            size: value.size,
            spacing: value.spacing,
            pattern: value.pattern,
            patterns_per_loop: value.patterns_per_loop,
            tone: value.tone.into(),
            background_mix: value.background_mix,
            alpha: value.alpha,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAmbientMeteor {
    pub x: f32,
    pub y: f32,
    pub dx: f32,
    pub dy: f32,
    pub tail: f32,
    pub start: f32,
    pub duration: f32,
    pub alpha: f32,
}

impl From<AmbientMeteor> for FfiAmbientMeteor {
    fn from(value: AmbientMeteor) -> Self {
        Self {
            x: value.x,
            y: value.y,
            dx: value.dx,
            dy: value.dy,
            tail: value.tail,
            start: value.start,
            duration: value.duration,
            alpha: value.alpha,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAmbientScene {
    pub loop_millis: u32,
    pub rays: Option<FfiAmbientRays>,
    pub dot_grid: Option<FfiAmbientDotGrid>,
    pub staves: Vec<FfiAmbientStaff>,
    pub sprites: Vec<FfiAmbientSprite>,
    pub meteors: Vec<FfiAmbientMeteor>,
    pub clouds: Vec<FfiAmbientCloudLayer>,
}

impl From<AmbientScene> for FfiAmbientScene {
    fn from(value: AmbientScene) -> Self {
        Self {
            loop_millis: value.loop_millis,
            rays: value.rays.map(Into::into),
            dot_grid: value.dot_grid.map(Into::into),
            staves: value.staves.into_iter().map(Into::into).collect(),
            sprites: value.sprites.into_iter().map(Into::into).collect(),
            meteors: value.meteors.into_iter().map(Into::into).collect(),
            clouds: value.clouds.into_iter().map(Into::into).collect(),
        }
    }
}

/// Recipe of a shaped background, or `None` when `style_id` has none.
/// Call once per style; the renderer evaluates it at the current loop phase.
#[uniffi::export]
pub fn ambient_scene(style_id: String) -> Option<FfiAmbientScene> {
    core_themes::ambient_scene(&style_id).map(Into::into)
}

/// Scene tones for the given theme colors.
#[uniffi::export]
pub fn ambient_palette(primary: u32, secondary: u32, background: u32) -> FfiAmbientPalette {
    core_themes::ambient_palette(primary, secondary, background).into()
}

/// Distance outside the canvas at which travelling sprites wrap around.
#[uniffi::export]
pub fn ambient_wrap_margin() -> f32 {
    core_themes::AMBIENT_WRAP_MARGIN
}
