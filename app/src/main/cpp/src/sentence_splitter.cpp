#include "echoread/sentence_splitter.h"

#include <cctype>
#include <unordered_set>

#include "echoread/text_processor.h"

namespace echoread {
namespace {

// Titles / abbreviations after which a period does NOT end a sentence.
const std::unordered_set<std::string>& abbreviations() {
    static const std::unordered_set<std::string> kAbbr = {
        "mr", "mrs", "ms", "dr", "prof", "sr", "jr", "st", "vs", "etc",
        "e.g", "i.e", "inc", "ltd", "co", "dept", "est", "approx",
        "no", "fig", "vol", "pp", "ch", "sec", "min", "max",
        "a.m", "p.m", "am", "pm", "hr", "yrs", "mos", "ft",
        "ph", "bros", "gen", "sgt", "cpl", "lt", "col", "maj", "cmdr",
    };
    return kAbbr;
}

// Decode one UTF-8 code point at position i; advances i.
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

// Does this code point plausibly start a new sentence?
bool starts_sentence_cp(uint32_t cp) {
    if (cp < 0x80) {
        return std::isupper(cp) || std::isdigit(cp) ||
               cp == '"' || cp == '\'' || cp == '(';
    }
    // Cyrillic uppercase (incl. Ё/Ё variants and Ukrainian/Belarusian)
    if ((cp >= 0x0410 && cp <= 0x042F) || (cp >= 0x0400 && cp <= 0x040F)) return true;
    // Greek uppercase
    if (cp >= 0x0391 && cp <= 0x03A9) return true;
    // Latin-1 uppercase (À..Þ without ×)
    if (cp >= 0x00C0 && cp <= 0x00DE && cp != 0x00D7) return true;
    // Opening quotes
    if (cp == 0x2018 || cp == 0x201C || cp == 0x00AB) return true;
    return false;
}

// Extract the lowercase word ending just before position `end` (exclusive).
std::string last_word(std::string_view s, size_t end) {
    size_t start = end;
    while (start > 0 && (std::isalpha(static_cast<unsigned char>(s[start - 1])) ||
                         s[start - 1] == '.')) {
        start--;
    }
    return std::string(s.substr(start, end - start));
}

bool ends_with_abbreviation(std::string_view s, size_t dot_pos) {
    std::string w = last_word(s, dot_pos);
    // strip trailing dots, keep internal ones ("e.g")
    while (!w.empty() && w.back() == '.') w.pop_back();
    if (w.empty()) return false;
    for (auto& ch : w)
        ch = static_cast<char>(std::tolower(static_cast<unsigned char>(ch)));
    return abbreviations().count(w) > 0;
}

} // namespace

std::vector<std::string> split_sentences(const std::string& text) {
    // Pre-sanitize (URLs/emoji/symbols) so dots inside URLs cannot create
    // fake sentence boundaries. Newlines are preserved for hard splits.
    const std::string src = sanitize_for_tts(text, true);

    std::vector<std::string> result;
    std::string current;
    current.reserve(64);

    size_t i = 0;
    const size_t n = src.size();

    // Push a sanitized chunk, weak-splitting very long runs at commas /
    // spaces so no single utterance exceeds ~220 characters.
    auto push_long = [](const std::string& s, std::vector<std::string>& out) {
        const size_t LIMIT = 220;
        std::string rest = s;
        while (rest.size() > LIMIT) {
            size_t p = rest.find_last_of(",;:", LIMIT);
            if (p == std::string::npos || p < LIMIT / 3) {
                p = rest.find_last_of(' ', LIMIT);
            }
            if (p == std::string::npos || p < LIMIT / 3) {
                p = LIMIT - 1;  // hard cut (no delimiter found)
            }
            out.push_back(rest.substr(0, p + 1));
            rest = rest.substr(p + 1);
            size_t b = rest.find_first_not_of(' ');
            if (b != std::string::npos) rest = rest.substr(b);
        }
        if (!rest.empty()) out.push_back(rest);
    };

    auto flush = [&]() {
        std::string cleaned = sanitize_for_tts(current, false);
        if (!cleaned.empty()) push_long(cleaned, result);
        current.clear();
    };

    while (i < n) {
        char c = src[i];

        if (c == '\n') {
            flush();  // hard boundary: chat lines are separate thoughts
            i++;
            continue;
        }

        if (c == '.' || c == '!' || c == '?') {
            // Skip spaces/tabs and consecutive terminators ("?!", "..."),
            // then look at the next code point.
            size_t j = i + 1;
            while (j < n && (src[j] == ' ' || src[j] == '\t' || src[j] == '.' ||
                             src[j] == '!' || src[j] == '?')) {
                j++;
            }

            bool at_end = (j >= n);
            bool starts_new = false;
            if (!at_end) {
                size_t jj = j;
                uint32_t cp = decode_utf8(src, jj);
                starts_new = starts_sentence_cp(cp);
            }

            // Swallow consecutive terminators ("?!", "...") and a trailing
            // closing quote/bracket as part of this sentence.
            size_t k = j;
            while (k < n && (src[k] == '.' || src[k] == '!' || src[k] == '?')) k++;
            if (k < n && (src[k] == '"' || src[k] == '\'' || src[k] == ')' ||
                          src[k] == ']')) {
                k++;
            }

            bool period = (c == '.');
            bool abbr = period && ends_with_abbreviation(src, i);
            bool decimal = period && i > 0 &&
                           std::isdigit(static_cast<unsigned char>(src[i - 1])) &&
                           j < n &&
                           std::isdigit(static_cast<unsigned char>(src[j]));

            current.append(src, i, k - i);
            if (!abbr && !decimal && (at_end || starts_new)) {
                flush();
            }
            i = k;
            continue;
        }

        // Semicolon: weak boundary, only for longer clauses.
        if (c == ';' && current.size() > 40) {
            flush();
            i++;
            continue;
        }

        current += c;
        i++;
    }

    flush();
    return result;
}

} // namespace echoread