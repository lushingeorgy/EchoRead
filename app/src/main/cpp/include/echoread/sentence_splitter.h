#pragma once
#include <string>
#include <vector>

namespace echoread {

// Splits raw chat text into speakable sentence chunks.
// - splits on . ! ? (with abbreviation / decimal guards)
// - always splits on newlines (chat messages are often multi-line)
// - weak-splits on ';' and on ',' for very long runs
// - each chunk is sanitized for TTS and trimmed; empty chunks dropped
std::vector<std::string> split_sentences(const std::string& text);

} // namespace echoread