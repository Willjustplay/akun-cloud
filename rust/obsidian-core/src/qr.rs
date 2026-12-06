use crate::crypto::{
    decode_base64_flexible, decrypt_string, derive_key, encrypt_string, EncryptedEnvelope,
    MasterKey, VaultMeta, MIN_KDF_ITERATIONS,
};
use crate::models::GitHubAuthMethod;
use crate::{VaultError, VaultResult};
#[cfg(feature = "desktop")]
use ab_glyph::{Font, FontRef, PxScale, ScaleFont};
#[cfg(feature = "desktop")]
use image::{imageops, DynamicImage, GrayImage, ImageBuffer, ImageFormat, Luma, Rgba, RgbaImage};
#[cfg(feature = "desktop")]
use qrcode::{EcLevel, QrCode};
use serde::{Deserialize, Serialize};
use std::fmt;
#[cfg(feature = "desktop")]
use std::io::Cursor;
#[cfg(feature = "desktop")]
use std::path::Path;

pub const QR_APP_TAG: &str = "OBSIDIAN_VAULT_QR";
pub const QR_FORMAT_VERSION: u32 = 1;

#[cfg(feature = "desktop")]
static BRAND_LOGO_PNG: &[u8] = include_bytes!("../assets/obsidian_vault_logo.png");
#[cfg(feature = "desktop")]
static INTER_FONT_TTF: &[u8] = include_bytes!("../assets/inter.ttf");

/// Wire-compatible secret payload stored encrypted inside `OBSIDIAN_VAULT_QR` v1.
#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct QrLoginSecretPayload {
    pub owner: String,
    pub repo: String,
    pub branch: String,
    pub token: String,
    #[serde(default = "default_auth_method_str")]
    pub auth_method: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub oauth_client_id: Option<String>,
}

fn default_auth_method_str() -> String {
    GitHubAuthMethod::OauthAuto.as_str().to_string()
}

impl fmt::Debug for QrLoginSecretPayload {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("QrLoginSecretPayload")
            .field("owner", &self.owner)
            .field("repo", &self.repo)
            .field("branch", &self.branch)
            .field("token", &"[REDACTED]")
            .field("auth_method", &self.auth_method)
            .finish()
    }
}

/// Outer QR JSON envelope matching Android `EncryptedQrLoginEnvelope`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct EncryptedQrLoginEnvelope {
    pub app: String,
    pub v: u32,
    pub s: String,
    pub it: u32,
    pub iv: String,
    pub ct: String,
}

pub fn encode_encrypted_qr_payload(
    secret: &QrLoginSecretPayload,
    vault_meta: &VaultMeta,
    master_key: &MasterKey,
) -> VaultResult<String> {
    let plaintext_json = serde_json::to_string(secret)
        .map_err(|e| VaultError::Qr(format!("Failed to serialize QR secret: {e}")))?;
    let encrypted = encrypt_string(&plaintext_json, master_key)?;
    let envelope = EncryptedQrLoginEnvelope {
        app: QR_APP_TAG.to_string(),
        v: QR_FORMAT_VERSION,
        s: vault_meta.salt_base64.clone(),
        it: vault_meta.kdf_iterations,
        iv: encrypted.iv,
        ct: encrypted.ct,
    };
    serde_json::to_string(&envelope)
        .map_err(|e| VaultError::Qr(format!("Failed to serialize QR envelope: {e}")))
}

pub fn parse_envelope(raw_qr_text: &str) -> VaultResult<EncryptedQrLoginEnvelope> {
    let trimmed = raw_qr_text.trim();
    if !(trimmed.starts_with('{') && trimmed.ends_with('}')) {
        return Err(VaultError::Qr(
            "This QR code is not an ObsidianVault Login QR.".into(),
        ));
    }
    let envelope: EncryptedQrLoginEnvelope = serde_json::from_str(trimmed)
        .map_err(|_| VaultError::Qr("This QR code is not an ObsidianVault Login QR.".into()))?;

    if envelope.app != QR_APP_TAG {
        return Err(VaultError::Qr(
            "Unrecognized QR code. Import an ObsidianVault Encrypted Login QR.".into(),
        ));
    }
    if envelope.v != QR_FORMAT_VERSION {
        return Err(VaultError::Qr(format!(
            "Unsupported Login QR version (v{}). Update ObsidianVault and try again.",
            envelope.v
        )));
    }
    if envelope.s.trim().is_empty()
        || envelope.iv.trim().is_empty()
        || envelope.ct.trim().is_empty()
        || envelope.it < MIN_KDF_ITERATIONS
    {
        return Err(VaultError::Qr(
            "Corrupted ObsidianVault Login QR payload.".into(),
        ));
    }
    Ok(envelope)
}

pub fn decrypt_qr_payload(
    envelope: &EncryptedQrLoginEnvelope,
    master_password: &str,
) -> VaultResult<(QrLoginSecretPayload, MasterKey)> {
    if master_password.trim().is_empty() {
        return Err(VaultError::InvalidInput(
            "Enter your Master Password to decrypt this Login QR.".into(),
        ));
    }
    let salt = decode_base64_flexible(&envelope.s)
        .map_err(|_| VaultError::Qr("Corrupted salt in Login QR.".into()))?;
    let derived_key = derive_key(master_password, &salt, envelope.it)?;

    let plaintext_json = decrypt_string(
        &EncryptedEnvelope {
            v: 1,
            alg: "AES-256-GCM".into(),
            iv: envelope.iv.clone(),
            ct: envelope.ct.clone(),
        },
        &derived_key,
    )
    .map_err(|_| {
        VaultError::AuthFailed("Incorrect Master Password for this Login QR.".into())
    })?;

    let payload: QrLoginSecretPayload = serde_json::from_str(&plaintext_json)
        .map_err(|_| VaultError::Qr("Decrypted Login QR payload is invalid.".into()))?;

    if payload.owner.trim().is_empty()
        || payload.repo.trim().is_empty()
        || payload.token.trim().is_empty()
    {
        return Err(VaultError::Qr(
            "Login QR is missing required GitHub credentials.".into(),
        ));
    }
    Ok((payload, derived_key))
}

#[cfg(feature = "desktop")]
mod desktop_imaging {
    use super::*;

/// Renders a crisp black-on-white QR code RGBA image with quiet zone margin.
pub fn generate_qr_image(content: &str, size_px: u32) -> VaultResult<RgbaImage> {
    let code = QrCode::with_error_correction_level(content.as_bytes(), EcLevel::M)
        .map_err(|e| VaultError::Qr(format!("Failed to encode QR matrix: {e}")))?;
    let modules = code.width() as u32;
    let margin_modules = 2u32;
    let total_modules = modules + margin_modules * 2;
    let scale = (size_px / total_modules).max(2);
    let actual_size = total_modules * scale;

    let mut img = RgbaImage::from_pixel(actual_size, actual_size, Rgba([255, 255, 255, 255]));
    for my in 0..modules {
        for mx in 0..modules {
            if code[(mx as usize, my as usize)] == qrcode::Color::Dark {
                let px0 = (mx + margin_modules) * scale;
                let py0 = (my + margin_modules) * scale;
                for dy in 0..scale {
                    for dx in 0..scale {
                        img.put_pixel(px0 + dx, py0 + dy, Rgba([0, 0, 0, 255]));
                    }
                }
            }
        }
    }

    if actual_size != size_px {
        Ok(imageops::resize(
            &img,
            size_px,
            size_px,
            imageops::FilterType::Nearest,
        ))
    } else {
        Ok(img)
    }
}

/// Renders a branded ObsidianVault Encrypted Login QR Recovery Card as PNG bytes.
pub fn generate_recovery_card_png(qr_content: &str, qr_size_px: u32) -> VaultResult<Vec<u8>> {
    let qr_img = generate_qr_image(qr_content, qr_size_px)?;
    let padding = 64u32;
    let logo_size = 108u32;
    let header_height = 232u32;
    let footer_height = 92u32;
    let total_width = qr_size_px + padding * 2;
    let total_height = qr_size_px + header_height + footer_height + padding;

    let mut card = RgbaImage::from_pixel(total_width, total_height, Rgba([255, 255, 255, 255]));

    // Draw embedded Obsidian crystal logo centered at top
    if let Ok(logo_dyn) = image::load_from_memory(BRAND_LOGO_PNG) {
        let logo_rgba = imageops::resize(
            &logo_dyn.to_rgba8(),
            logo_size,
            logo_size,
            imageops::FilterType::Lanczos3,
        );
        let left = ((total_width - logo_size) / 2) as i64;
        imageops::overlay(&mut card, &logo_rgba, left, 28);
    }

    // Draw crisp centered Inter typography header & footer
    if let Ok(font) = FontRef::try_from_slice(INTER_FONT_TTF) {
        draw_centered_text(
            &mut card,
            &font,
            "ObsidianVault · Encrypted Login QR",
            36.0,
            174.0,
            [11, 14, 20],
        );
        draw_centered_text(
            &mut card,
            &font,
            "AES-256-GCM Protected · Master Password Required",
            22.0,
            210.0,
            [71, 85, 105],
        );
        draw_centered_text(
            &mut card,
            &font,
            "Scan or import in ObsidianVault on Android or Windows to restore your cloud vault",
            20.0,
            (header_height + qr_size_px + 52) as f32,
            [71, 85, 105],
        );
    }

    // Composite QR code in center
    imageops::overlay(&mut card, &qr_img, padding as i64, header_height as i64);

    let mut out = Cursor::new(Vec::new());
    DynamicImage::ImageRgba8(card)
        .write_to(&mut out, ImageFormat::Png)
        .map_err(|e| VaultError::Qr(format!("Failed to encode Recovery Card PNG: {e}")))?;
    Ok(out.into_inner())
}

fn draw_centered_text(
    canvas: &mut RgbaImage,
    font: &FontRef<'_>,
    text: &str,
    px_size: f32,
    baseline_y: f32,
    rgb: [u8; 3],
) {
    let scale = PxScale::from(px_size);
    let scaled = font.as_scaled(scale);

    // Measure total advance width
    let mut total_w = 0.0f32;
    let mut prev_id = None;
    for ch in text.chars() {
        let gid = scaled.glyph_id(ch);
        if let Some(prev) = prev_id {
            total_w += scaled.kern(prev, gid);
        }
        total_w += scaled.h_advance(gid);
        prev_id = Some(gid);
    }

    let mut cursor_x = (canvas.width() as f32 - total_w) * 0.5;
    let mut prev_id = None;
    for ch in text.chars() {
        let gid = scaled.glyph_id(ch);
        if let Some(prev) = prev_id {
            cursor_x += scaled.kern(prev, gid);
        }
        let glyph = gid.with_scale_and_position(scale, ab_glyph::point(cursor_x, baseline_y));
        if let Some(outlined) = font.outline_glyph(glyph) {
            let bounds = outlined.px_bounds();
            outlined.draw(|gx, gy, coverage| {
                let px = bounds.min.x as i32 + gx as i32;
                let py = bounds.min.y as i32 + gy as i32;
                if px >= 0
                    && py >= 0
                    && (px as u32) < canvas.width()
                    && (py as u32) < canvas.height()
                {
                    let a = coverage.clamp(0.0, 1.0);
                    if a > 0.004 {
                        let dst = canvas.get_pixel(px as u32, py as u32).0;
                        let blend = |fg: u8, bg: u8| -> u8 {
                            ((fg as f32) * a + (bg as f32) * (1.0 - a)).round() as u8
                        };
                        canvas.put_pixel(
                            px as u32,
                            py as u32,
                            Rgba([
                                blend(rgb[0], dst[0]),
                                blend(rgb[1], dst[1]),
                                blend(rgb[2], dst[2]),
                                255,
                            ]),
                        );
                    }
                }
            });
        }
        cursor_x += scaled.h_advance(gid);
        prev_id = Some(gid);
    }
}

/// Decodes an ObsidianVault QR code from raw PNG/JPEG/WebP file bytes using multi-pass preprocessing.
pub fn decode_qr_from_image_bytes(bytes: &[u8]) -> VaultResult<String> {
    let img = image::load_from_memory(bytes)
        .map_err(|e| VaultError::Qr(format!("Unable to read selected image file: {e}")))?;
    decode_qr_from_dynamic_image(&img).ok_or_else(|| {
        VaultError::Qr(
            "No QR code found in this image. Choose a clear ObsidianVault Login QR PNG or screenshot."
                .into(),
        )
    })
}

pub fn decode_qr_from_file(path: &Path) -> VaultResult<String> {
    let bytes = std::fs::read(path)
        .map_err(|e| VaultError::Qr(format!("Failed to read image file: {e}")))?;
    decode_qr_from_image_bytes(&bytes)
}

fn decode_qr_from_dynamic_image(img: &DynamicImage) -> Option<String> {
    let base_gray = if img.width().max(img.height()) > 1600 {
        img.resize(1600, 1600, imageops::FilterType::Triangle)
            .to_luma8()
    } else {
        img.to_luma8()
    };

    // Pass 1: native grayscale
    if let Some(decoded) = try_rqrr_decode(&base_gray) {
        return Some(decoded);
    }

    // Pass 2: moderate downscale (handles high-DPI screenshots / anti-aliased scaling)
    if base_gray.width().max(base_gray.height()) > 900 {
        let smaller = DynamicImage::ImageLuma8(base_gray.clone())
            .resize(900, 900, imageops::FilterType::Triangle)
            .to_luma8();
        if let Some(decoded) = try_rqrr_decode(&smaller) {
            return Some(decoded);
        }
    }

    // Pass 3: contrast-normalized grayscale (handles dark photos of screens)
    let enhanced = stretch_contrast(&base_gray);
    try_rqrr_decode(&enhanced)
}

fn try_rqrr_decode(gray: &GrayImage) -> Option<String> {
    let mut prepared = rqrr::PreparedImage::prepare(gray.clone());
    let grids = prepared.detect_grids();
    let mut fallback: Option<String> = None;
    for grid in grids {
        if let Ok((_meta, content)) = grid.decode() {
            if content.contains(QR_APP_TAG) {
                return Some(content);
            }
            if fallback.is_none() && !content.trim().is_empty() {
                fallback = Some(content);
            }
        }
    }
    fallback
}

fn stretch_contrast(gray: &GrayImage) -> GrayImage {
    let mut min_v = 255u8;
    let mut max_v = 0u8;
    for p in gray.pixels() {
        min_v = min_v.min(p.0[0]);
        max_v = max_v.max(p.0[0]);
    }
    if max_v <= min_v + 16 {
        return gray.clone();
    }
    let range = (max_v - min_v) as f32;
    ImageBuffer::from_fn(gray.width(), gray.height(), |x, y| {
        let v = gray.get_pixel(x, y).0[0];
        let norm = (((v - min_v) as f32) / range * 255.0).clamp(0.0, 255.0) as u8;
        Luma([norm])
    })
}
}

#[cfg(feature = "desktop")]
pub use desktop_imaging::*;

