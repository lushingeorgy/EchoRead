#include "echoread/message_queue.h"

#include <algorithm>

namespace echoread {

long long MessageQueue::add(Message m) {
    std::lock_guard<std::mutex> lk(mu_);
    if (m.id == 0) {
        m.id = next_auto_id_++;
    } else {
        next_auto_id_ = std::max(next_auto_id_, m.id + 1);
        auto it = index_.find(m.id);
        if (it != index_.end()) {
            // Upsert: replace in place, keep position.
            msgs_[it->second] = std::move(m);
            return m.id;
        }
    }
    index_[m.id] = msgs_.size();
    msgs_.push_back(std::move(m));
    return m.id;
}

bool MessageQueue::contains(long long id) const {
    std::lock_guard<std::mutex> lk(mu_);
    return index_.find(id) != index_.end();
}

std::optional<Message> MessageQueue::get(long long id) const {
    std::lock_guard<std::mutex> lk(mu_);
    auto it = index_.find(id);
    if (it == index_.end()) return std::nullopt;
    return msgs_[it->second];
}

size_t MessageQueue::index_of(long long id) const {
    std::lock_guard<std::mutex> lk(mu_);
    auto it = index_.find(id);
    if (it == index_.end()) return static_cast<size_t>(-1);
    return it->second;
}

size_t MessageQueue::size() const {
    std::lock_guard<std::mutex> lk(mu_);
    return msgs_.size();
}

bool MessageQueue::empty() const {
    std::lock_guard<std::mutex> lk(mu_);
    return msgs_.empty();
}

bool MessageQueue::mark_read(long long id) {
    std::lock_guard<std::mutex> lk(mu_);
    auto it = index_.find(id);
    if (it == index_.end()) return false;
    msgs_[it->second].read = true;
    return true;
}

size_t MessageQueue::mark_read_from(long long id) {
    std::lock_guard<std::mutex> lk(mu_);
    auto it = index_.find(id);
    if (it == index_.end()) return 0;
    size_t count = 0;
    for (size_t k = it->second; k < msgs_.size(); k++) {
        if (!msgs_[k].read) {
            msgs_[k].read = true;
            count++;
        }
    }
    return count;
}

size_t MessageQueue::unread_count() const {
    std::lock_guard<std::mutex> lk(mu_);
    size_t count = 0;
    for (const auto& m : msgs_)
        if (!m.read) count++;
    return count;
}

std::vector<Message> MessageQueue::snapshot() const {
    std::lock_guard<std::mutex> lk(mu_);
    return msgs_;
}

std::vector<long long> MessageQueue::ids_from(long long id, const std::string& app) const {
    std::lock_guard<std::mutex> lk(mu_);
    std::vector<long long> out;
    auto it = index_.find(id);
    if (it == index_.end()) return out;
    for (size_t k = it->second; k < msgs_.size(); k++) {
        if (app.empty() || msgs_[k].app == app) out.push_back(msgs_[k].id);
    }
    return out;
}

std::vector<long long> MessageQueue::unread_ids() const {
    std::lock_guard<std::mutex> lk(mu_);
    std::vector<long long> out;
    for (const auto& m : msgs_)
        if (!m.read) out.push_back(m.id);
    return out;
}

void MessageQueue::clear() {
    std::lock_guard<std::mutex> lk(mu_);
    msgs_.clear();
    index_.clear();
}

} // namespace echoread