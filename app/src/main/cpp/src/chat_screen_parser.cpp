#include "echoread/chat_screen_parser.h"

namespace echoread {
namespace {

// Normalizes a captured string for comparison and storage:
//  - CRLF and lone CR become LF;
//  - runs of spaces/tabs collapse to a single space (indentation after a
//    newline is dropped entirely);
//  - trailing spaces/tabs before a newline are removed;
//  - leading/trailing whitespace (spaces, tabs, newlines) is trimmed.
std::string normalize(const std::string& in) {
    std::string out;
    out.reserve(in.size());
    bool prev_space = false;
    for (size_t i = 0; i < in.size(); i++) {
        char c = in[i];
        if (c == '\r') {
            if (i + 1 < in.size() && in[i + 1] == '\n') continue;  // the \n handles it
            c = '\n';
        }
        if (c == '\n') {
            while (!out.empty() && (out.back() == ' ' || out.back() == '\t'))
                out.pop_back();
            out += '\n';
            prev_space = false;
            continue;
        }
        if (c == ' ' || c == '\t') {
            // Skip repeated spaces and any indentation right after a newline.
            if (prev_space || out.empty() || out.back() == '\n') continue;
            out += ' ';
            prev_space = true;
            continue;
        }
        out += c;
        prev_space = false;
    }
    size_t b = 0;
    size_t e = out.size();
    while (b < e && (out[b] == ' ' || out[b] == '\t' || out[b] == '\n')) b++;
    while (e > b && (out[e - 1] == ' ' || out[e - 1] == '\t' || out[e - 1] == '\n')) e--;
    return out.substr(b, e - b);
}

} // namespace

std::vector<Message> parse_chat_screen(const std::vector<ChatCell>& cells,
                                       const std::string& app,
                                       const std::string& appName) {
    std::vector<Message> out;
    std::string last_key;
    bool have_last = false;
    for (const auto& cell : cells) {
        std::string text = normalize(cell.text);
        if (text.empty()) continue;  // empty bubble / separator row
        std::string sender = normalize(cell.sender);
        std::string label = normalize(cell.timestamp_label);
        std::string key = sender + "\x1f" + text + "\x1f" + label;
        if (have_last && key == last_key) continue;  // overlapping capture
        have_last = true;
        last_key = key;

        Message m;
        m.app = app;
        m.appName = appName;
        m.sender = sender;
        m.text = std::move(text);
        m.read = false;
        m.timestamp = cell.timestamp;
        out.push_back(std::move(m));
    }
    return out;
}

} // namespace echoread