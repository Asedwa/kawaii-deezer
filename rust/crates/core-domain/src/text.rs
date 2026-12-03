//! Text helpers shared by all crates.

/// Folds Turkish letters and common Latin diacritics to ASCII.
fn fold_letter(c: char) -> char {
    match c {
        'ş' => 's',
        'ğ' => 'g',
        'ı' => 'i',
        'ö' | 'ò' | 'ó' | 'ô' | 'õ' | 'ø' => 'o',
        'ü' | 'ù' | 'ú' | 'û' => 'u',
        'ç' | 'ć' | 'č' => 'c',
        'à' | 'á' | 'â' | 'ã' | 'ä' | 'å' => 'a',
        'è' | 'é' | 'ê' | 'ë' => 'e',
        'ì' | 'í' | 'î' | 'ï' => 'i',
        'ñ' => 'n',
        'ś' | 'š' => 's',
        'ž' | 'ź' | 'ż' => 'z',
        _ => c,
    }
}

/// Lowercases, drops bracketed text and punctuation, and folds diacritics so
/// names compare equal regardless of case, accents or Turkish letters.
pub fn normalize_for_match(value: &str) -> String {
    let mut out = String::with_capacity(value.len());
    let mut paren_depth: usize = 0;
    let mut bracket_depth: usize = 0;
    let mut last_was_space = true;

    for ch in value.chars() {
        match ch {
            '(' => {
                paren_depth += 1;
                if !last_was_space {
                    out.push(' ');
                    last_was_space = true;
                }
            }
            ')' => {
                paren_depth = paren_depth.saturating_sub(1);
            }
            '[' => {
                bracket_depth += 1;
                if !last_was_space {
                    out.push(' ');
                    last_was_space = true;
                }
            }
            ']' => {
                bracket_depth = bracket_depth.saturating_sub(1);
            }
            _ if paren_depth > 0 || bracket_depth > 0 => {}
            _ if ch.is_alphanumeric() => {
                if ch == 'İ' {
                    out.push('i');
                    last_was_space = false;
                    continue;
                }
                for lc in ch.to_lowercase() {
                    out.push(fold_letter(lc));
                }
                last_was_space = false;
            }
            _ => {
                if !last_was_space {
                    out.push(' ');
                    last_was_space = true;
                }
            }
        }
    }

    out.trim().to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn strips_bracketed_suffixes() {
        assert_eq!(
            normalize_for_match("Make Believe (Remastered) [Live]"),
            "make believe"
        );
    }

    #[test]
    fn folds_turkish_letters() {
        assert_eq!(normalize_for_match("Şebnem Ferah"), "sebnem ferah");
        assert_eq!(normalize_for_match("ĞÜÖÇİI ğüöçıi"), "guocii guocii");
    }

    #[test]
    fn folds_common_diacritics() {
        assert_eq!(normalize_for_match("Beyoncé"), "beyonce");
        assert_eq!(normalize_for_match("Björk"), "bjork");
    }
}
