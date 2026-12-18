#pragma once
#include <mutex>
#include <optional>
#include <unordered_map>
#include <vector>

#include "echoread/message.h"

namespace echoread {

// Thread-safe FIFO store of captured chat messages, kept in insertion
// (chronological) order. Used as the source for playback playlists.
class MessageQueue {
public:
    MessageQueue() = default;

    // Adds or upserts a message. If m.id == 0 an id is auto-assigned.
    // Returns the stored id.
    long long add(Message m);

    bool contains(long long id) const;
    std::optional<Message> get(long long id) const;
    size_t index_of(long long id) const;   // npos-style: SIZE_MAX if missing
    size_t size() const;
    bool empty() const;

    bool mark_read(long long id);
    // Marks this message and every message after it as read.
    // Returns how many messages were marked.
    size_t mark_read_from(long long id);
    size_t unread_count() const;

    // All messages in insertion order.
    std::vector<Message> snapshot() const;

    // Playlist builders.
    // ids from the given message to the end; if app is non-empty only
    // messages of that app are included.
    std::vector<long long> ids_from(long long id, const std::string& app = "") const;
    // ids of all unread messages, oldest first.
    std::vector<long long> unread_ids() const;

    void clear();

private:
    mutable std::mutex mu_;
    std::vector<Message> msgs_;
    std::unordered_map<long long, size_t> index_;
    long long next_auto_id_ = 1;
};

} // namespace echoread