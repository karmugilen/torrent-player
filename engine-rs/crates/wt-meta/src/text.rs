//! Lenient text decoding for torrent metadata and magnet display names.

/// Decode bencoded or percent-decoded bytes into a UTF-8 `String`.
///
/// Valid UTF-8 is always returned verbatim. When bytes are not valid UTF-8,
/// legacy Windows-874 / TIS-620 Thai byte sequences (common in older Thai
/// `.torrent` files, `ut_metadata` payloads, and magnet `dn` parameters) are
/// decoded to Unicode instead of turning into U+FFFD replacement characters.
pub(crate) fn decode_torrent_text(bytes: &[u8]) -> String {
    if let Ok(s) = std::str::from_utf8(bytes) {
        return s.to_owned();
    }
    if let Some(thai) = decode_windows874_if_thai(bytes) {
        return thai;
    }
    String::from_utf8_lossy(bytes).into_owned()
}

fn is_thai_byte(b: u8) -> bool {
    matches!(b, 0xA1..=0xDA | 0xDF..=0xFB)
}

fn is_thai_combining(b: u8) -> bool {
    matches!(b, 0xD1 | 0xD4..=0xDA | 0xE7..=0xEE)
}

fn is_thai_consonant(b: u8) -> bool {
    matches!(b, 0xA1..=0xCE)
}

fn decode_windows874_if_thai(bytes: &[u8]) -> Option<String> {
    let mut out = String::with_capacity(bytes.len() * 2);
    let mut has_thai = false;
    let mut prev_allows_combining = false;
    for (i, &b) in bytes.iter().enumerate() {
        // Reject orphan Thai combining marks (e.g. Latin-1 'é' = 0xE9 after ASCII 'f').
        if is_thai_combining(b) && !prev_allows_combining {
            return None;
        }
        // Reject isolated single high bytes embedded next to ASCII letters (e.g. Latin-1 "España", "São").
        if is_thai_byte(b) {
            let prev_is_thai = i > 0 && is_thai_byte(bytes[i - 1]);
            let next_is_thai = i + 1 < bytes.len() && is_thai_byte(bytes[i + 1]);
            if !prev_is_thai && !next_is_thai {
                let prev_ascii_alpha = i > 0 && bytes[i - 1].is_ascii_alphabetic();
                let next_ascii_alpha = i + 1 < bytes.len() && bytes[i + 1].is_ascii_alphabetic();
                if prev_ascii_alpha || next_ascii_alpha {
                    return None;
                }
            }
        }
        let ch = match b {
            0x00..=0x7F => b as char,
            0x80 => '\u{20AC}',
            0x85 => '\u{2026}',
            0x91 => '\u{2018}',
            0x92 => '\u{2019}',
            0x93 => '\u{201C}',
            0x94 => '\u{201D}',
            0x95 => '\u{2022}',
            0x96 => '\u{2013}',
            0x97 => '\u{2014}',
            0xA0 => '\u{00A0}',
            0xA1..=0xDA => {
                has_thai = true;
                char::from_u32(0x0E01 + u32::from(b - 0xA1))?
            }
            0xDF..=0xFB => {
                has_thai = true;
                char::from_u32(0x0E3F + u32::from(b - 0xDF))?
            }
            _ => return None,
        };
        prev_allows_combining = is_thai_consonant(b) || is_thai_combining(b);
        out.push(ch);
    }
    has_thai.then_some(out)
}

#[cfg(test)]
mod tests {
    use super::decode_torrent_text;

    #[test]
    fn valid_utf8_thai_is_preserved() {
        let s = "ทดสอบไฟล์ภาษาไทย.mkv";
        assert_eq!(decode_torrent_text(s.as_bytes()), s);
    }

    #[test]
    fn windows874_thai_is_decoded() {
        // "ทดสอบ" in Windows-874 / TIS-620: B7 B4 CA CD BA
        let bytes = [0xB7, 0xB4, 0xCA, 0xCD, 0xBA, b'.', b'm', b'k', b'v'];
        assert_eq!(decode_torrent_text(&bytes), "ทดสอบ.mkv");
    }

    #[test]
    fn windows874_baht_and_punctuation_decoded() {
        // 0x85 (ellipsis), 0x93/0x94 (smart quotes), 0xDF (฿), 0xA1 (ก)
        let bytes = [0x93, 0xA1, 0x94, 0x20, 0xDF, 0x85];
        assert_eq!(decode_torrent_text(&bytes), "\u{201C}ก\u{201D} ฿\u{2026}");
    }

    #[test]
    fn invalid_non_thai_bytes_fall_back_to_lossy() {
        // 0xFF is undefined in Windows-874
        let bytes = [0xB7, 0xFF, b'a'];
        assert_eq!(decode_torrent_text(&bytes), "\u{FFFD}\u{FFFD}a");
    }

    #[test]
    fn latin1_accented_filenames_are_not_misdecoded_as_thai() {
        // "Café.mkv" in Windows-1252 / ISO-8859-1 (0xE9 = 'é')
        let cafe = [b'C', b'a', b'f', 0xE9, b'.', b'm', b'k', b'v'];
        assert_eq!(decode_torrent_text(&cafe), "Caf\u{FFFD}.mkv");

        // "España.mkv" in ISO-8859-1 (0xF1 = 'ñ')
        let espana = [b'E', b's', b'p', b'a', 0xF1, b'a', b'.', b'm', b'k', b'v'];
        assert_eq!(decode_torrent_text(&espana), "Espa\u{FFFD}a.mkv");
    }
}
