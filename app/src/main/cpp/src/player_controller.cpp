#include "echoread/player_controller.h"

#include <sstream>

#include "echoread/sentence_splitter.h"

namespace echoread {
namespace {

std::string escape_json(const std::string& in) {
    std::string out;
    out.reserve(in.size() + 8);
    for (char c : in) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (static_cast<unsigned char>(c) < 0x20) {
                    char buf[8];
                    snprintf(buf, sizeof(buf), "\\u%04x", c);
                    out += buf;
                } else {
                    out += c;
                }
        }
    }
    return out;
}

} // namespace

PlayerController::PlayerController(MessageQueue& queue) : queue_(queue) {}

// --- library ---------------------------------------------------------------

long long PlayerController::enqueue(const Message& m) {
    std::lock_guard<std::mutex> lk(mu_);
    return queue_.add(m);
}

size_t PlayerController::queued_count() const {
    std::lock_guard<std::mutex> lk(mu_);
    return queue_.size();
}

size_t PlayerController::unread_count() const {
    std::lock_guard<std::mutex> lk(mu_);
    return queue_.unread_count();
}

// --- playback commands -----------------------------------------------------

bool PlayerController::play_message(long long id) {
    std::lock_guard<std::mutex> lk(mu_);
    if (!queue_.contains(id)) return false;
    playlist_.clear();
    playlist_.push_back(id);
    pos_ = 0;
    if (!load_current()) {
        finish();
        return true;
    }
    state_ = PlayerState::Playing;
    emit_speak();
    return true;
}

bool PlayerController::read_from(long long id, const std::string& app) {
    std::lock_guard<std::mutex> lk(mu_);
    auto ids = queue_.ids_from(id, app);
    if (ids.empty()) return false;
    return start_playlist(std::move(ids));
}

bool PlayerController::read_from_first_unread() {
    std::lock_guard<std::mutex> lk(mu_);
    auto ids = queue_.unread_ids();
    if (ids.empty()) return false;
    return start_playlist(std::move(ids));
}

bool PlayerController::start_playlist(std::vector<long long> ids) {
    playlist_ = std::move(ids);
    pos_ = 0;
    if (!load_current()) {
        finish();
        return true;
    }
    state_ = PlayerState::Playing;
    emit_speak();
    return true;
}

bool PlayerController::load_current() {
    while (pos_ < playlist_.size()) {
        auto msg = queue_.get(playlist_[pos_]);
        if (msg.has_value()) {
            chunks_ = split_sentences(msg->text);
            if (!chunks_.empty()) {
                current_id_ = msg->id;
                chunk_idx_ = 0;
                return true;
            }
        }
        pos_++;
    }
    chunks_.clear();
    return false;
}

void PlayerController::emit_speak() {
    pending_.kind = PlayEvent::Kind::Speak;
    pending_.text = chunks_[chunk_idx_];
    pending_.message_id = current_id_;
    pending_.sentence_index = static_cast<int>(chunk_idx_);
    pending_.sentence_count = static_cast<int>(chunks_.size());
    pending_.playlist_position = static_cast<int>(pos_);
    pending_.playlist_size = static_cast<int>(playlist_.size());
    has_pending_ = true;
}

void PlayerController::finish() {
    state_ = PlayerState::Idle;
    playlist_.clear();
    pos_ = 0;
    chunks_.clear();
    chunk_idx_ = 0;
    current_id_ = 0;
    pending_.kind = PlayEvent::Kind::Done;
    pending_.text.clear();
    pending_.message_id = 0;
    pending_.sentence_index = 0;
    pending_.sentence_count = 0;
    pending_.playlist_position = 0;
    pending_.playlist_size = 0;
    has_pending_ = true;
}

bool PlayerController::pause() {
    std::lock_guard<std::mutex> lk(mu_);
    if (state_ != PlayerState::Playing) return false;
    state_ = PlayerState::Paused;
    return true;
}

bool PlayerController::resume() {
    std::lock_guard<std::mutex> lk(mu_);
    if (state_ != PlayerState::Paused) return false;
    state_ = PlayerState::Playing;
    emit_speak();
    return true;
}

bool PlayerController::stop() {
    std::lock_guard<std::mutex> lk(mu_);
    if (state_ == PlayerState::Idle) return false;
    finish();
    return true;
}

bool PlayerController::skip_sentence(int direction) {
    std::lock_guard<std::mutex> lk(mu_);
    if (state_ == PlayerState::Idle) return false;
    if (direction > 0) {
        if (chunk_idx_ + 1 < chunks_.size()) {
            chunk_idx_++;
        } else {
            // Current message finished: move to the next one.
            queue_.mark_read(current_id_);
            read_log_.push_back(current_id_);
            pos_++;
            if (!load_current()) {
                finish();
                return true;
            }
        }
    } else {
        if (chunk_idx_ == 0) return false;  // clamped at message start
        chunk_idx_--;
    }
    emit_speak();
    return true;
}

bool PlayerController::skip_message(int direction) {
    std::lock_guard<std::mutex> lk(mu_);
    if (state_ == PlayerState::Idle) return false;
    if (direction > 0) {
        if (pos_ + 1 >= playlist_.size()) {
            queue_.mark_read(current_id_);
            read_log_.push_back(current_id_);
            finish();
            return true;
        }
        queue_.mark_read(current_id_);
        read_log_.push_back(current_id_);
        pos_++;
    } else {
        if (pos_ == 0) return false;
        pos_--;
    }
    if (!load_current()) {
        finish();
        return true;
    }
    emit_speak();
    return true;
}

void PlayerController::on_chunk_done() {
    std::lock_guard<std::mutex> lk(mu_);
    if (state_ != PlayerState::Playing) return;  // ignore stale callbacks
    if (chunk_idx_ + 1 < chunks_.size()) {
        chunk_idx_++;
        emit_speak();
        return;
    }
    // Current message fully spoken -> mark read, advance.
    queue_.mark_read(current_id_);
    read_log_.push_back(current_id_);
    pos_++;
    if (!load_current()) {
        finish();
        return;
    }
    emit_speak();
}

void PlayerController::clear_queue() {
    std::lock_guard<std::mutex> lk(mu_);
    if (state_ != PlayerState::Idle) finish();
    queue_.clear();
}

std::vector<long long> PlayerController::take_read_log() {
    std::lock_guard<std::mutex> lk(mu_);
    auto out = std::move(read_log_);
    read_log_.clear();
    return out;
}

bool PlayerController::mark_read_now(long long id) {
    std::lock_guard<std::mutex> lk(mu_);
    if (!queue_.mark_read(id)) return false;
    read_log_.push_back(id);
    return true;
}

bool PlayerController::take_event(PlayEvent& out) {
    std::lock_guard<std::mutex> lk(mu_);
    if (!has_pending_) return false;
    out = pending_;
    has_pending_ = false;
    return true;
}

// --- settings ----------------------------------------------------------------

void PlayerController::set_speed(float s) {
    std::lock_guard<std::mutex> lk(mu_);
    if (s < kMinSpeed) s = kMinSpeed;
    if (s > kMaxSpeed) s = kMaxSpeed;
    speed_ = s;
}

float PlayerController::speed() const {
    std::lock_guard<std::mutex> lk(mu_);
    return speed_;
}

void PlayerController::set_voice(std::string voice) {
    std::lock_guard<std::mutex> lk(mu_);
    voice_ = std::move(voice);
}

const std::string& PlayerController::voice() const {
    std::lock_guard<std::mutex> lk(mu_);
    return voice_;
}

// --- state -------------------------------------------------------------------

PlayerState PlayerController::state() const {
    std::lock_guard<std::mutex> lk(mu_);
    return state_;
}

long long PlayerController::current_message_id() const {
    std::lock_guard<std::mutex> lk(mu_);
    return current_id_;
}

int PlayerController::sentence_index() const {
    std::lock_guard<std::mutex> lk(mu_);
    return chunks_.empty() ? -1 : static_cast<int>(chunk_idx_);
}

int PlayerController::sentence_count() const {
    std::lock_guard<std::mutex> lk(mu_);
    return static_cast<int>(chunks_.size());
}

int PlayerController::playlist_position() const {
    std::lock_guard<std::mutex> lk(mu_);
    return playlist_.empty() ? -1 : static_cast<int>(pos_);
}

int PlayerController::playlist_size() const {
    std::lock_guard<std::mutex> lk(mu_);
    return static_cast<int>(playlist_.size());
}

const char* PlayerController::state_name(PlayerState s) {
    switch (s) {
        case PlayerState::Playing: return "playing";
        case PlayerState::Paused: return "paused";
        default: return "idle";
    }
}

std::string PlayerController::state_json() const {
    std::lock_guard<std::mutex> lk(mu_);
    std::ostringstream os;
    os << "{\"state\":\"" << state_name(state_) << "\""
       << ",\"messageId\":" << current_id_
       << ",\"sentence\":" << (chunks_.empty() ? -1 : static_cast<int>(chunk_idx_))
       << ",\"sentenceCount\":" << chunks_.size()
       << ",\"position\":" << (playlist_.empty() ? -1 : static_cast<int>(pos_))
       << ",\"size\":" << playlist_.size()
       << ",\"speed\":" << speed_
       << ",\"voice\":\"" << escape_json(voice_) << "\""
       << ",\"unreadCount\":" << queue_.unread_count()
       << ",\"queuedCount\":" << queue_.size()
       << "}";
    return os.str();
}

} // namespace echoread