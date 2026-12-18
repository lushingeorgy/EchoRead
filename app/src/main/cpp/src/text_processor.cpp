#include "echoread/text_processor.h"

#include <cctype>
#include <string_view>

namespace echoread {
namespace {

// Decode one UTF-8 code unit sequence at position i.
// Returns the code point and advances i past it. Invalid bytes are
// passed through as-is (replaced with U+FFFD only when clearly invalid).
uint32_t decode_utf8(const std::string& s, size_t& i) {
    unsigned char c = static_cast<unsigned char>(s[i]);
    auto cont = [&](size_t k) {
        return k < s.size() && (static_cast<unsigned char>(s[k]) & 0xC0) == 0x80;
    };
    if (c < 0x80) { i += 1; return c; }
    if ((c & 0xE0) == 0xC0 && cont(i + 1)) {
        uint32_t cp = ((c & 0x1F) << 6) | (s[i + 1] & 0x3F);
        i += 2; return cp;
    }
    if ((c & 0xF0) == 0xE0 && cont(i + 1) && cont(i + 2)) {
        uint32_t cp = ((c & 0x0F) << 12) | ((s[i + 1] & 0x3F) << 6) | (s[i + 2] & 0x3F);
        i += 3; return cp;
    }
    if ((c & 0xF8) == 0xF0 && cont(i + 1) && cont(i + 2) && cont(i + 3)) {
        uint32_t cp = ((c & 0x07) << 18) | ((s[i + 1] & 0x3F) << 12) |
                      ((s[i + 2] & 0x3F) << 6) | (s[i + 3] & 0x3F);
        i += 4; return cp;
    }
    i += 1;
    return 0xFFFD;
}

bool is_emoji_cp(uint32_t cp) {
    // Common emoji / pictograph / symbol ranges (BMP + SMP).
    return (cp >= 0x1F000 && cp <= 0x1FAFF)   // emoticons, symbols, pictographs, transport
        || (cp >= 0x2600 && cp <= 0x27BF)     // misc symbols + dingbats
        || (cp >= 0x2B00 && cp <= 0x2BFF)     // arrows / stars (incl. ⭐ ⬆)
        || (cp >= 0x1F1E6 && cp <= 0x1F1FF)   // regional indicators (flags)
        || cp == 0x200D                        // ZWJ
        || cp == 0xFE0F || cp == 0xFE0E        // variation selectors
        || (cp >= 0x2190 && cp <= 0x21FF)     // arrows
        || (cp >= 0x2700 && cp <= 0x27BF)
        || (cp >= 0x1F900 && cp <= 0x1F9FF);
}

} // namespace

std::string sanitize_for_tts(const std::string& text, bool keep_newlines) {
    std::string out;
    out.reserve(text.size() + 16);

    size_t i = 0;
    while (i < text.size()) {
        const size_t start = i;
        // decode_utf8 advances i past the code point.
        uint32_t cp = decode_utf8(text, i);

        // --- URLs: swallow until whitespace, then say "link" -------------
        if (text.compare(start, 4, "http") == 0 ||
            text.compare(start, 4, "www.") == 0) {
            size_t j = i;
            while (j < text.size() &&
                   !std::isspace(static_cast<unsigned char>(text[j]))) {
                j++;
            }
            out += " link ";
            i = j;
            continue;
        }

        // --- emoji: drop entirely -----------------------------------------
        if (is_emoji_cp(cp)) {
            continue;
        }

        // --- symbol spell-out ---------------------------------------------
        switch (cp) {
            case '<':
                if (text.compare(start, 2, "<3") == 0) {
                    out += " love ";
                    i = start + 2;
                    continue;
                }
                out += " less ";
                continue;  // i already advanced past '<'
            case '>':
                if (text.compare(start, 2, "=>") == 0) {
                    out += " then ";
                    i = start + 2;
                    continue;
                }
                out += " greater ";
                continue;
            case '&': out += " and "; continue;
            case '@': out += " at "; continue;
            case '#': out += " number "; continue;
            case '%': out += " percent"; continue;
            case '+': out += " plus "; continue;
            case '=': out += " equals "; continue;
            case '^': out += " to the power of "; continue;
            case '~': out += " approximately "; continue;
            case '|': out += " or "; continue;
            case '_': continue;  // markdown italics marker
            case '*': continue;  // markdown bold marker
            case '`': continue;
            default: break;
        }

        if (cp == '\n') {
            if (keep_newlines) out += '\n';
            else out += ' ';
            continue;
        }
        if (cp == '\r') continue;
        if (cp == '\t') { out += ' '; continue; }

        // Re-encode the code point (i is already past it).
        if (cp < 0x80) {
            out += static_cast<char>(cp);
        } else if (cp < 0x800) {
            out += static_cast<char>(0xC0 | (cp >> 6));
            out += static_cast<char>(0x80 | (cp & 0x3F));
        } else if (cp < 0x10000) {
            out += static_cast<char>(0xE0 | (cp >> 12));
            out += static_cast<char>(0x80 | ((cp >> 6) & 0x3F));
            out += static_cast<char>(0x80 | (cp & 0x3F));
        } else {
            out += static_cast<char>(0xF0 | (cp >> 18));
            out += static_cast<char>(0x80 | ((cp >> 12) & 0x3F));
            out += static_cast<char>(0x80 | ((cp >> 6) & 0x3F));
            out += static_cast<char>(0x80 | (cp & 0x3F));
        }
    }

    // Collapse repeated spaces (keep newlines when requested).
    std::string collapsed;
    collapsed.reserve(out.size());
    bool in_space = false;
    for (char ch : out) {
        if (ch == ' ') {
            if (!in_space) collapsed += ' ';
            in_space = true;
        } else {
            collapsed += ch;
            in_space = false;
        }
    }

    // Trim.
    size_t b = collapsed.find_first_not_of(" \n\t");
    if (b == std::string::npos) return "";
    size_t e = collapsed.find_last_not_of(" \n\t");
    return collapsed.substr(b, e - b + 1);
}

} // namespace echoread