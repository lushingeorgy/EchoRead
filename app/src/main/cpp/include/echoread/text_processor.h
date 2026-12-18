#pragma once
#include <string>

namespace echoread {

// Turns raw chat text into something a TTS engine can read naturally.
// Handles URLs, e-mails, markdown links, emoji, symbols (<3, &, @, %, ...),
// and collapses whitespace. When keep_newlines is true, newline characters
// are preserved (used before sentence splitting).
std::string sanitize_for_tts(const std::string& text, bool keep_newlines = false);

} // namespace echoread