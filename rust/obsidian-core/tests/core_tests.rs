use obsidian_core::crypto::{
    create_vault_meta, decrypt_string, derive_key, encrypt_string, evaluate_password_strength,
    generate_password, generate_salt, verify_key_against_meta, EncryptedEnvelope, StrengthLevel,
    VaultMeta,
};
use obsidian_core::models::{
    AccountPayload, DecryptedItemData, GitHubAuthMethod, NotePayload, SyncStatus,
};
use obsidian_core::qr::{
    decode_qr_from_image_bytes, decrypt_qr_payload, encode_encrypted_qr_payload,
    generate_qr_image, generate_recovery_card_png, parse_envelope, QrLoginSecretPayload,
    QR_APP_TAG, QR_FORMAT_VERSION,
};
use obsidian_core::vault::VaultService;
use tempfile::tempdir;

#[test]
fn aes_256_gcm_and_vault_meta_roundtrip_and_redaction() {
    let salt = generate_salt();
    let key = derive_key("Obsidian#Master!2026", &salt, 10_000).expect("derive key");
    let dbg = format!("{key:?}");
    assert!(dbg.contains("REDACTED"));

    let meta = create_vault_meta(&key, &salt, 10_000).expect("create meta");
    assert!(verify_key_against_meta(&key, &meta));

    let wrong_key = derive_key("WrongPassword#123", &salt, 10_000).expect("derive wrong");
    assert!(!verify_key_against_meta(&wrong_key, &meta));

    // Verify wire-compatible JSON keys matching Android Moshi adapters
    let meta_json = serde_json::to_string(&meta).expect("serialize meta");
    assert!(meta_json.contains("\"kdfAlgorithm\":\"PBKDF2WithHmacSHA256\""));
    assert!(meta_json.contains("\"kdfIterations\":10000"));
    assert!(meta_json.contains("\"saltBase64\":"));
    assert!(meta_json.contains("\"verificationCanary\":"));
    let parsed: VaultMeta = serde_json::from_str(&meta_json).expect("deserialize meta");
    assert_eq!(parsed, meta);

    let env = encrypt_string("top-secret-vault-record", &key).expect("encrypt");
    let decrypted = decrypt_string(&env, &key).expect("decrypt");
    assert_eq!(decrypted, "top-secret-vault-record");

    // Tampered ciphertext must fail GCM authentication
    let mut tampered = env.clone();
    tampered.ct = format!("A{}", &tampered.ct[1..]);
    assert!(decrypt_string(&tampered, &key).is_err());
}

#[test]
fn encrypted_login_qr_and_branded_recovery_card_roundtrip() {
    let password = "Obsidian#QrTest!2026";
    let salt = generate_salt();
    let key = derive_key(password, &salt, 10_000).expect("derive key");
    let meta = create_vault_meta(&key, &salt, 10_000).expect("create meta");

    let secret = QrLoginSecretPayload {
        owner: "Willjustplay".into(),
        repo: "obsidian-vault-db".into(),
        branch: "main".into(),
        token: "gho_superSecretTokenValue999".into(),
        auth_method: GitHubAuthMethod::OauthAuto.as_str().into(),
        oauth_client_id: Some("Ov23liExampleClient".into()),
    };

    // Debug output must never leak token
    assert!(!format!("{secret:?}").contains("gho_superSecretTokenValue999"));

    let qr_json = encode_encrypted_qr_payload(&secret, &meta, &key).expect("encode QR");
    // Zero plaintext leakage in QR string
    assert!(!qr_json.contains("gho_superSecretTokenValue999"));
    assert!(!qr_json.contains("Willjustplay"));
    assert!(!qr_json.contains("obsidian-vault-db"));

    // 1) Raw QR image encode & decode
    let qr_img = generate_qr_image(&qr_json, 640).expect("render QR image");
    let mut raw_png = std::io::Cursor::new(Vec::new());
    image::DynamicImage::ImageRgba8(qr_img)
        .write_to(&mut raw_png, image::ImageFormat::Png)
        .expect("encode png");
    let decoded_raw = decode_qr_from_image_bytes(raw_png.get_ref()).expect("decode raw QR");
    assert_eq!(decoded_raw, qr_json);

    // 2) Full Branded Recovery Card PNG (with Obsidian crystal logo & Inter text) encode & decode
    let card_png = generate_recovery_card_png(&qr_json, 680).expect("render recovery card");
    assert!(card_png.starts_with(b"\x89PNG\r\n\x1a\n"));
    let decoded_card = decode_qr_from_image_bytes(&card_png).expect("decode recovery card QR");
    assert_eq!(decoded_card, qr_json);

    // 3) Parse & decrypt
    let env = parse_envelope(&decoded_card).expect("parse envelope");
    assert_eq!(env.app, QR_APP_TAG);
    assert_eq!(env.v, QR_FORMAT_VERSION);

    let (restored, derived_key) = decrypt_qr_payload(&env, password).expect("decrypt QR");
    assert_eq!(restored, secret);
    assert!(verify_key_against_meta(&derived_key, &meta));

    // Wrong password rejected
    assert!(decrypt_qr_payload(&env, "WrongPass#999").is_err());

    // Random non-vault QR rejected
    assert!(parse_envelope("https://github.com/Willjustplay/akun-cloud").is_err());
}

#[test]
fn vault_service_full_lifecycle_crud_password_rotation_and_logout() {
    let dir = tempdir().expect("tempdir");
    let mut svc = VaultService::open_in_dir(dir.path()).expect("open service");

    assert!(!svc.is_initialized().expect("check init"));
    assert!(!svc.is_unlocked());

    // Create vault
    svc.create_new_vault("VaultPass#2026!").expect("create vault");
    assert!(svc.is_initialized().expect("init true"));
    assert!(svc.is_unlocked());

    // Save custom OAuth client ID & auto-lock setting (should survive logout!)
    svc.save_custom_oauth_client_id("Ov23liPersistMe")
        .expect("save client id");
    svc.set_auto_lock_minutes(15).expect("set auto lock");

    // Save GitHub config manually so Login QR generation works
    svc.save_manual_github_config("Willjustplay", "obsidian-vault-db", "main", "ghp_secret123")
        .expect("save github config");

    // CRUD: Account, Note, File
    let acc_id = svc
        .save_account(
            None,
            AccountPayload {
                title: "GitHub Main".into(),
                username: "will@example.com".into(),
                password: "S3cure!AccountPassword".into(),
                url: "https://github.com".into(),
                notes: "2FA enabled".into(),
                tags: vec!["dev".into(), "work".into()],
                is_favorite: true,
            },
        )
        .expect("save account");

    let note_id = svc
        .save_note(
            None,
            NotePayload {
                title: "Recovery Codes".into(),
                content: "CODE-1111\nCODE-2222".into(),
                tags: vec!["backup".into()],
                is_favorite: false,
            },
        )
        .expect("save note");

    let file_id = svc
        .save_file(
            None,
            "SSH Key".into(),
            "id_ed25519.pub".into(),
            "text/plain".into(),
            Some(b"ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAITestKey"),
            None,
            0,
            "Work laptop key".into(),
            vec!["ssh".into()],
            false,
        )
        .expect("save file");

    let items = svc.list_decrypted_items().expect("list items");
    assert_eq!(items.len(), 3);
    let counts = svc.pending_sync_counts().expect("counts");
    assert_eq!(counts.to_push, 3);

    // Generate Encrypted Login QR while unlocked
    let qr_payload = svc
        .generate_encrypted_login_qr_payload()
        .expect("generate login qr");
    let qr_env = parse_envelope(&qr_payload).expect("parse generated qr");
    let (qr_secret, _) = decrypt_qr_payload(&qr_env, "VaultPass#2026!").expect("decrypt qr");
    assert_eq!(qr_secret.owner, "Willjustplay");
    assert_eq!(qr_secret.repo, "obsidian-vault-db");
    assert_eq!(qr_secret.token, "ghp_secret123");

    // Rotate Master Password and verify all 3 items decrypt with new password
    let re_encrypted = svc
        .change_master_password("VaultPass#2026!", "NewFortress#2027!")
        .expect("change master password");
    assert_eq!(re_encrypted, 3);

    svc.lock();
    assert!(!svc.is_unlocked());
    assert!(svc.unlock_with_password("VaultPass#2026!").is_err());
    svc.unlock_with_password("NewFortress#2027!")
        .expect("unlock with new password");

    let after_rotate = svc.list_decrypted_items().expect("list after rotate");
    assert_eq!(after_rotate.len(), 3);
    assert!(after_rotate.iter().any(|i| i.id == acc_id));
    assert!(after_rotate.iter().any(|i| i.id == note_id));
    let file_item = after_rotate.iter().find(|i| i.id == file_id).expect("file item");
    if let DecryptedItemData::File(f) = &file_item.data {
        let raw = VaultService::decode_file_bytes(f).expect("decode file");
        assert_eq!(raw, b"ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAITestKey");
    } else {
        panic!("Expected File item");
    }

    // Delete unsynced item removes immediately
    svc.delete_item(&note_id).expect("delete note");
    assert_eq!(svc.list_decrypted_items().expect("list").len(), 2);
    assert_eq!(file_item.sync_status, SyncStatus::PendingPush);

    // Full Account & Repository Logout
    svc.logout_and_reset().expect("logout");
    assert!(!svc.is_unlocked());
    assert!(!svc.is_initialized().expect("not init after logout"));
    let cfg = svc.get_github_config().expect("cfg after logout");
    assert!(!cfg.is_configured());
    assert_eq!(cfg.custom_oauth_client_id, "Ov23liPersistMe");
    assert_eq!(svc.get_security_settings().expect("sec").auto_lock_minutes, 15);
}

#[test]
fn android_wire_format_json_parses_cleanly_in_rust() {
    // Exact JSON shapes emitted by Android Kotlin Moshi adapters
    let android_env = r#"{"v":1,"alg":"AES-256-GCM","iv":"AAAAAAAAAAAAAAAA","ct":"BBBBBBBBBBBBBBBBBBBBBB=="}"#;
    let parsed_env: EncryptedEnvelope = serde_json::from_str(android_env).expect("parse android env");
    assert_eq!(parsed_env.v, 1);
    assert_eq!(parsed_env.alg, "AES-256-GCM");

    let android_account = r#"{"title":"Gmail","username":"u@gmail.com","password":"pw","url":"https://mail.google.com","notes":"","tags":["personal"],"isFavorite":true}"#;
    let acc: AccountPayload = serde_json::from_str(android_account).expect("parse android account");
    assert_eq!(acc.title, "Gmail");
    assert!(acc.is_favorite);
    assert_eq!(acc.tags, vec!["personal"]);

    let pwd = generate_password(24, true, true, true, true, true);
    assert_eq!(pwd.chars().count(), 24);
    let strength = evaluate_password_strength(&pwd);
    assert_eq!(strength.level, StrengthLevel::Fortress);
}

#[test]
fn java_android_jce_ciphertext_decrypts_identically_in_rust() {
    // Ciphertext produced by Java JCE PBKDF2WithHmacSHA256 (10,000 iters) + AES/GCM/NoPadding (128-bit tag),
    // identical to Android Aes256Crypto.kt.
    let salt = obsidian_core::crypto::decode_base64_flexible(
        "AwoRGB8mLTQ7QklQV15lbHN6gYiPlp2kq7K5wMfO1dw=",
    )
    .expect("decode salt");
    let key = derive_key("CrossPlatform#Android2Rust!2026", &salt, 10_000).expect("derive key");
    let envelope = EncryptedEnvelope {
        v: 1,
        alg: "AES-256-GCM".into(),
        iv: "BRAbJjE8R1JdaHN+".into(),
        ct: "XCxdf7z5juXdWgbn/ThwlDxOwiIuwQXZKxJY56IZ4t8Xh1yxnYtz8v8R0dfM7yrOTJxFCc2kY2Uu2P0aBsKz3z8SBfY5z+awF7o/pqjgassN8Z/Au2aOB+vVWpCvGsXd09pDMYpZUEa/xstRh82V8BjG6YplSJSbAxtf0bVshuPF9ACGp3fyVXdhAMrJiX0KYhD0nbtVCkpzaGb5d7uE/vhl41q+SJzD2b9y2rujsAglMvhXxl+vRbeHyHv0fckYzeVxGg==".into(),
    };
    let decrypted_json = decrypt_string(&envelope, &key).expect("decrypt Android JCE ciphertext");
    let acc: AccountPayload =
        serde_json::from_str(&decrypted_json).expect("parse decrypted Android account JSON");
    assert_eq!(acc.title, "Android Account");
    assert_eq!(acc.username, "will@android.dev");
    assert_eq!(acc.password, "P@ssFromAPK!");
    assert_eq!(acc.url, "https://github.com");
    assert_eq!(acc.notes, "Synced from APK");
    assert_eq!(acc.tags, vec!["android", "rust"]);
    assert!(acc.is_favorite);
}
