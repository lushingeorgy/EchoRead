#pragma once
#include <string>
#include <vector>

#include "echoread/message.h"

namespace echoread {

// One message cell captured from a chat screen by the accessibility layer.
struct ChatCell {
    std::string sender;          // sender / group-member name; "" if not shown
    std::string text;            // message body as displayed (may be multi-line)
    std::string timestamp_label; // displayed time label, e.g. "12:34"; "" if absent
    long long timestamp = 0;     // unix seconds when the platform knows it, else 0
};

// spec §4.1 / §5.1: turn a captured chat screen into an ordered list of
// messages, oldest visible first, ready for the player queue.
//
// Rules:
//  - Input order is the on-screen top-to-bottom order (oldest first, the way
//    chat apps display a conversation).
//  - Cells whose text is empty or whitespace-only are dropped: empty bubbles
//    and separator rows are not messages.
//  - Text is normalized: CRLF/CR become LF, runs of spaces/tabs collapse to
//    one space, leading/trailing whitespace is trimmed. Newlines inside a
//    message are preserved (the sentence splitter handles them).
//  - Sender names and timestamp labels are trimmed the same way; an absent
//    sender stays empty.
//  - Consecutive duplicate cells (same sender, normalized text and timestamp
//    label) are collapsed to one: overlapping screen captures while the chat
//    scrolls report the same cell twice.
//  - Output Message.id stays 0 and Message.read stays false. MessageQueue
//    assigns the stable id on add(); the read flag is set by the player only
//    when a message has been fully read aloud (spec §5.3). There is no
//    unread concept (spec §7).
std::vector<Message> parse_chat_screen(const std::vector<ChatCell>& cells,
                                       const std::string& app,
                                       const std::string& appName);

} // namespace echoread