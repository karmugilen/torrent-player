//! SHA-1 of piece data through `ring`, which picks the CPU's SHA-1
//! instructions (ARMv8 on phones) at run time.
use ring::digest::{Context, SHA1_FOR_LEGACY_USE_ONLY};

pub(crate) struct PieceSha1(Context);

impl PieceSha1 {
    pub fn new() -> Self {
        Self(Context::new(&SHA1_FOR_LEGACY_USE_ONLY))
    }

    pub fn update(&mut self, data: &[u8]) {
        self.0.update(data);
    }

    pub fn finish(self) -> [u8; 20] {
        let mut out = [0u8; 20];
        out.copy_from_slice(self.0.finish().as_ref());
        out
    }

    pub fn digest(data: &[u8]) -> [u8; 20] {
        let mut hasher = Self::new();
        hasher.update(data);
        hasher.finish()
    }
}
