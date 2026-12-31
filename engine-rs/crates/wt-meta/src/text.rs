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

/// Obsolete or poetic Windows-874 bytes that virtually never appear in modern
/// Thai media filenames, while colliding heavily with common CP1251 Cyrillic
/// letters (`о`, `п`, `н`, `ъ`, `ы`, `Ъ`) and GBK trail bytes.
fn is_obsolete_thai_byte(b: u8) -> bool {
    matches!(
        b,
        0xA3 | 0xA5 | 0xC6 | 0xDA | 0xED | 0xEE | 0xEF | 0xFA | 0xFB
    )
}

fn is_thai_consonant(b: u8) -> bool {
    matches!(b, 0xA1..=0xCE) && !is_obsolete_thai_byte(b)
}

fn is_rare_thai_consonant(b: u8) -> bool {
    matches!(
        b,
        0xA6 | 0xAC | 0xAE | 0xAF | 0xB0 | 0xB1 | 0xB2 | 0xC4 | 0xCC
    )
}

fn is_thai_above_below_vowel(b: u8) -> bool {
    matches!(b, 0xD1 | 0xD4..=0xD9)
}

fn is_thai_following_vowel(b: u8) -> bool {
    matches!(b, 0xD0 | 0xD2 | 0xD3)
}

fn is_thai_leading_vowel(b: u8) -> bool {
    matches!(b, 0xE0..=0xE4)
}

fn is_thai_tone_or_sign(b: u8) -> bool {
    matches!(b, 0xE8..=0xEC)
}

fn is_thai_digit(b: u8) -> bool {
    matches!(b, 0xF0..=0xF9)
}

fn is_thai_letter_or_mark(b: u8) -> bool {
    is_thai_consonant(b)
        || is_thai_above_below_vowel(b)
        || is_thai_following_vowel(b)
        || is_thai_leading_vowel(b)
        || b == 0xE7
        || is_thai_tone_or_sign(b)
}

fn decode_windows874_if_thai(bytes: &[u8]) -> Option<String> {
    let mut out = String::with_capacity(bytes.len() * 2);
    let mut thai_consonants: usize = 0;
    let mut thai_vowels: usize = 0;
    let mut thai_letters: usize = 0;
    let mut thai_digits: usize = 0;
    let mut rare_consonants: usize = 0;
    let mut all_thai_in_cp1251_upper = true;
    let mut has_cp1251_upper_o = false;

    let mut prev: Option<u8> = None;
    let mut leading_before_consonant: Option<u8> = None;
    let mut letter_run_len: usize = 0;

    for (i, &b) in bytes.iter().enumerate() {
        if is_obsolete_thai_byte(b) {
            return None;
        }
        let next = bytes.get(i + 1).copied();
        // Reject isolated single high bytes embedded next to ASCII letters (e.g. Latin-1 "España", "São").
        if is_thai_byte(b) {
            let prev_is_thai = prev.is_some_and(is_thai_byte);
            let next_is_thai = next.is_some_and(is_thai_byte);
            if !prev_is_thai && !next_is_thai {
                let prev_ascii_alpha = prev.is_some_and(|p| p.is_ascii_alphabetic());
                let next_ascii_alpha = next.is_some_and(|n| n.is_ascii_alphabetic());
                if prev_ascii_alpha || next_ascii_alpha {
                    return None;
                }
            }
        }

        let ch = match b {
            0x00..=0x7F => {
                leading_before_consonant = None;
                letter_run_len = 0;
                b as char
            }
            0x80 => {
                leading_before_consonant = None;
                letter_run_len = 0;
                '\u{20AC}'
            }
            0x85 => {
                leading_before_consonant = None;
                letter_run_len = 0;
                '\u{2026}'
            }
            0x91 => {
                leading_before_consonant = None;
                letter_run_len = 0;
                '\u{2018}'
            }
            0x92 => {
                leading_before_consonant = None;
                letter_run_len = 0;
                '\u{2019}'
            }
            0x93 => {
                leading_before_consonant = None;
                letter_run_len = 0;
                '\u{201C}'
            }
            0x94 => {
                leading_before_consonant = None;
                letter_run_len = 0;
                '\u{201D}'
            }
            0x95 => {
                leading_before_consonant = None;
                letter_run_len = 0;
                '\u{2022}'
            }
            0x96 => {
                leading_before_consonant = None;
                letter_run_len = 0;
                '\u{2013}'
            }
            0x97 => {
                leading_before_consonant = None;
                letter_run_len = 0;
                '\u{2014}'
            }
            0xA0 => {
                leading_before_consonant = None;
                letter_run_len = 0;
                '\u{00A0}'
            }
            _ if is_thai_consonant(b) => {
                thai_consonants += 1;
                thai_letters += 1;
                letter_run_len += 1;
                // Don't penalise 'ฤ' (0xC4) when part of the unmistakable Thai digraph 'ฤๅ'.
                if is_rare_thai_consonant(b) && !(b == 0xC4 && next == Some(0xE5)) {
                    rare_consonants += 1;
                }
                if b < 0xC0 {
                    all_thai_in_cp1251_upper = false;
                }
                if b == 0xCE {
                    has_cp1251_upper_o = true;
                }
                leading_before_consonant = prev.filter(|&p| is_thai_leading_vowel(p));
                // 'ฉ', 'ผ', 'ฝ', 'ห' cannot end a multi-letter Thai word.
                if letter_run_len >= 2
                    && matches!(b, 0xA9 | 0xBC | 0xBD | 0xCB)
                    && !next.is_some_and(is_thai_letter_or_mark)
                {
                    return None;
                }
                char::from_u32(0x0E01 + u32::from(b - 0xA1))?
            }
            _ if is_thai_leading_vowel(b) => {
                // Leading vowels ('เ แ โ ใ ไ') must immediately precede a Thai consonant.
                if !next.is_some_and(is_thai_consonant) {
                    return None;
                }
                thai_vowels += 1;
                thai_letters += 1;
                letter_run_len += 1;
                all_thai_in_cp1251_upper = false;
                leading_before_consonant = None;
                char::from_u32(0x0E3F + u32::from(b - 0xDF))?
            }
            _ if is_thai_above_below_vowel(b) => {
                // Above/below vowels must directly follow a consonant and never combine with 'แ โ ใ ไ'.
                if !prev.is_some_and(is_thai_consonant) {
                    return None;
                }
                if matches!(leading_before_consonant, Some(0xE1..=0xE4)) {
                    return None;
                }
                // Mai han-akat ('ั', 0xD1) always takes a following consonant (optionally after a tone mark).
                if b == 0xD1 {
                    let after = match next {
                        Some(n) if matches!(n, 0xE8..=0xEB) => bytes.get(i + 2).copied(),
                        other => other,
                    };
                    if !after.is_some_and(is_thai_consonant) {
                        return None;
                    }
                }
                thai_vowels += 1;
                thai_letters += 1;
                letter_run_len += 1;
                leading_before_consonant = None;
                char::from_u32(0x0E01 + u32::from(b - 0xA1))?
            }
            0xE7 => {
                // Maitaikhu ('็') follows a consonant, never pairs with 'โ ใ ไ',
                // and only ends a syllable in 'ก็' (0xA1 0xE7).
                if !prev.is_some_and(is_thai_consonant)
                    || matches!(leading_before_consonant, Some(0xE2..=0xE4))
                    || (prev != Some(0xA1) && !next.is_some_and(is_thai_consonant))
                {
                    return None;
                }
                thai_letters += 1;
                letter_run_len += 1;
                all_thai_in_cp1251_upper = false;
                leading_before_consonant = None;
                '\u{0E47}'
            }
            _ if is_thai_tone_or_sign(b) => {
                // Tone marks / thanthakhat follow a consonant or an above/below vowel, never another tone mark.
                if !prev.is_some_and(|p| is_thai_consonant(p) || is_thai_above_below_vowel(p)) {
                    return None;
                }
                thai_letters += 1;
                letter_run_len += 1;
                all_thai_in_cp1251_upper = false;
                leading_before_consonant = None;
                char::from_u32(0x0E3F + u32::from(b - 0xDF))?
            }
            _ if is_thai_following_vowel(b) => {
                let valid_prev = if b == 0xD0 {
                    prev.is_some_and(|p| {
                        is_thai_consonant(p) || matches!(p, 0xE8..=0xEB) || p == 0xD2
                    })
                } else {
                    prev.is_some_and(|p| is_thai_consonant(p) || matches!(p, 0xE8..=0xEB))
                };
                if !valid_prev {
                    return None;
                }
                thai_vowels += 1;
                thai_letters += 1;
                letter_run_len += 1;
                leading_before_consonant = None;
                char::from_u32(0x0E01 + u32::from(b - 0xA1))?
            }
            0xE5 => {
                // Lakkhangyao ('ๅ') only follows 'ฤ' (0xC4).
                if prev != Some(0xC4) {
                    return None;
                }
                thai_vowels += 1;
                thai_letters += 1;
                letter_run_len += 1;
                all_thai_in_cp1251_upper = false;
                leading_before_consonant = None;
                '\u{0E45}'
            }
            0xCF => {
                // Paiyannoi ('ฯ') never starts a Thai run and only precedes 'ล' (0xC5, 'ฯลฯ').
                if !prev.is_some_and(is_thai_letter_or_mark)
                    || next.is_some_and(|n| is_thai_byte(n) && n != 0xC5)
                {
                    return None;
                }
                letter_run_len = 0;
                leading_before_consonant = None;
                '\u{0E2F}'
            }
            0xE6 => {
                // Maiyamok ('ๆ') requires preceding Thai text.
                if thai_consonants == 0 {
                    return None;
                }
                all_thai_in_cp1251_upper = false;
                letter_run_len = 0;
                leading_before_consonant = None;
                '\u{0E46}'
            }
            0xDF => {
                // Baht sign ('฿') is never glued directly to Thai letters (avoids GBK/CP1251 collisions).
                if prev.is_some_and(is_thai_letter_or_mark)
                    || next.is_some_and(is_thai_letter_or_mark)
                {
                    return None;
                }
                letter_run_len = 0;
                leading_before_consonant = None;
                '\u{0E3F}'
            }
            _ if is_thai_digit(b) => {
                // Reject Thai digits sandwiched inside Thai letters (common in GBK/CP1251).
                if prev.is_some_and(is_thai_letter_or_mark)
                    && next.is_some_and(is_thai_letter_or_mark)
                {
                    return None;
                }
                thai_digits += 1;
                all_thai_in_cp1251_upper = false;
                letter_run_len = 0;
                leading_before_consonant = None;
                char::from_u32(0x0E3F + u32::from(b - 0xDF))?
            }
            _ => return None,
        };
        prev = Some(b);
        out.push(ch);
    }

    if thai_consonants == 0 {
        return None;
    }
    if thai_digits > 0 && (thai_letters < 4 || thai_digits * 3 >= thai_letters) {
        return None;
    }
    if rare_consonants > 0 && rare_consonants * 5 >= thai_letters {
        return None;
    }
    if thai_letters >= 3 && all_thai_in_cp1251_upper && (thai_vowels == 0 || has_cp1251_upper_o) {
        return None;
    }
    if thai_vowels == 0 && thai_letters >= 8 {
        return None;
    }
    Some(out)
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

        // "หนังใหม่ 2024.mkv" in Windows-874
        let movie = [
            0xCB, 0xB9, 0xD1, 0xA7, 0xE3, 0xCB, 0xC1, 0xE8, b' ', b'2', b'0', b'2', b'4', b'.',
            b'm', b'k', b'v',
        ];
        assert_eq!(decode_torrent_text(&movie), "หนังใหม่ 2024.mkv");

        // "ตอนที่๑.mkv" in Windows-874 (with Thai digit)
        let ep = [0xB5, 0xCD, 0xB9, 0xB7, 0xD5, 0xE8, 0xF1, b'.', b'm', b'k', b'v'];
        assert_eq!(decode_torrent_text(&ep), "ตอนที่๑.mkv");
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

    #[test]
    fn cp1251_russian_filenames_are_not_misdecoded_as_thai() {
        // "Кино.mkv", "Привет мир.mkv", "Мир.mkv", "Курс.mkv", "КИНО.mkv" in CP1251
        let samples: &[&[u8]] = &[
            &[0xCA, 0xE8, 0xED, 0xEE, b'.', b'm', b'k', b'v'],
            &[
                0xCF, 0xF0, 0xE8, 0xE2, 0xE5, 0xF2, b' ', 0xEC, 0xE8, 0xF0, b'.', b'm', b'k', b'v',
            ],
            &[0xCC, 0xE8, 0xF0, b'.', b'm', b'k', b'v'],
            &[0xCA, 0xF3, 0xF0, 0xF1, b'.', b'm', b'k', b'v'],
            &[0xCA, 0xC8, 0xCD, 0xCE, b'.', b'm', b'k', b'v'],
        ];
        for &bytes in samples {
            assert_eq!(
                decode_torrent_text(bytes),
                String::from_utf8_lossy(bytes).into_owned()
            );
        }
    }

    #[test]
    fn gbk_chinese_filenames_are_not_misdecoded_as_thai() {
        // "电影.mkv", "测试.mkv", "视频.mkv", "高清电影.mkv", "动画.mkv", "封神.mkv" in GBK
        let samples: &[&[u8]] = &[
            &[0xB5, 0xE7, 0xD3, 0xB0, b'.', b'm', b'k', b'v'],
            &[0xB2, 0xE2, 0xCA, 0xD4, b'.', b'm', b'k', b'v'],
            &[0xCA, 0xD3, 0xC6, 0xB5, b'.', b'm', b'k', b'v'],
            &[
                0xB8, 0xDF, 0xC7, 0xE5, 0xB5, 0xE7, 0xD3, 0xB0, b'.', b'm', b'k', b'v',
            ],
            &[0xB6, 0xAF, 0xBB, 0xAD, b'.', b'm', b'k', b'v'],
            &[0xB7, 0xE2, 0xC9, 0xF1, b'.', b'm', b'k', b'v'],
        ];
        for &bytes in samples {
            assert_eq!(
                decode_torrent_text(bytes),
                String::from_utf8_lossy(bytes).into_owned()
            );
        }
    }
}
