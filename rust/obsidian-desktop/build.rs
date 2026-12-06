fn main() {
    #[cfg(windows)]
    {
        let mut res = winresource::WindowsResource::new();
        res.set_icon("assets/obsidian_vault.ico");
        res.set("ProductName", "ObsidianVault");
        res.set(
            "FileDescription",
            "ObsidianVault — AES-256-GCM Encrypted Cloud Password & File Vault",
        );
        res.set("CompanyName", "ObsidianVault");
        res.set("LegalCopyright", "ObsidianVault Contributors");
        if let Err(err) = res.compile() {
            println!("cargo:warning=Failed to embed Windows icon/resources: {err}");
        }
    }
}
