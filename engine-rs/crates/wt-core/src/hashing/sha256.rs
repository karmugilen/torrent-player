//! SHA-256 for BEP 52 verification, through `ring`.
//!
//! The `sha2` crate behind [`wt_meta::merkle`] is fine for the few hashes of
//! parsing, but verifying a download hashes every byte of it: `ring` uses the
//! ARMv8 SHA-256 instructions on phones (and SHA-NI on x86_64). These functions
//! give the same results as their `wt_meta::merkle` namesakes.

use ring::digest::{digest, SHA256};
use wt_meta::merkle::BLOCK_SIZE;

pub(super) fn sha256(data: &[u8]) -> [u8; 32] {
    let mut out = [0u8; 32];
    out.copy_from_slice(digest(&SHA256, data).as_ref());
    out
}

/// SHA-256 of a left/right pair (one Merkle parent).
pub(super) fn hash_pair(left: &[u8; 32], right: &[u8; 32]) -> [u8; 32] {
    let mut buf = [0u8; 64];
    buf[..32].copy_from_slice(left);
    buf[32..].copy_from_slice(right);
    sha256(&buf)
}

/// Merkle root of `hashes`, padded with `pad` to the next power of two.
pub(super) fn root_with_pad(mut hashes: Vec<[u8; 32]>, pad: [u8; 32]) -> [u8; 32] {
    if hashes.is_empty() {
        return sha256(&[]);
    }
    hashes.resize(hashes.len().next_power_of_two(), pad);
    while hashes.len() > 1 {
        for i in 0..hashes.len() / 2 {
            hashes[i] = hash_pair(&hashes[2 * i], &hashes[2 * i + 1]);
        }
        hashes.truncate(hashes.len() / 2);
    }
    hashes[0]
}

/// Merkle root of `data` in 16 KiB leaves, with zero leaves up to `min_length`
/// bytes (`wt_meta::merkle::Hash::sum_min_length`; 0 gives `sum`).
pub(super) fn piece_root(data: &[u8], min_length: usize) -> [u8; 32] {
    let mut leaves: Vec<[u8; 32]> = data.chunks(BLOCK_SIZE).map(sha256).collect();
    let min_leaves = min_length.div_ceil(BLOCK_SIZE);
    if leaves.len() < min_leaves {
        leaves.resize(min_leaves, [0u8; 32]);
    }
    root_with_pad(leaves, [0u8; 32])
}

#[cfg(test)]
mod tests {
    use super::*;
    use wt_meta::merkle::{root_with_pad_hash, Hash};

    #[test]
    fn matches_wt_meta_merkle() {
        let data: Vec<u8> = (0..9 * BLOCK_SIZE + 5).map(|i| (i * 31 / 7) as u8).collect();
        for len in [0, 1, BLOCK_SIZE - 1, BLOCK_SIZE, BLOCK_SIZE + 1, 3 * BLOCK_SIZE,
            4 * BLOCK_SIZE, 5 * BLOCK_SIZE + 100, data.len()]
        {
            let mut want = Hash::new();
            want.write(&data[..len]);
            assert_eq!(piece_root(&data[..len], 0), want.sum(), "sum of {len}");
            for min in [BLOCK_SIZE, 8 * BLOCK_SIZE, 16 * BLOCK_SIZE] {
                assert_eq!(piece_root(&data[..len], min), want.sum_min_length(min), "{len} in {min}");
            }
        }
        let layer: Vec<[u8; 32]> = (0..13u8).map(|i| [i; 32]).collect();
        for n in 0..=layer.len() {
            assert_eq!(root_with_pad(layer[..n].to_vec(), [9; 32]),
                root_with_pad_hash(&layer[..n], [9; 32]).unwrap());
        }
    }
}
