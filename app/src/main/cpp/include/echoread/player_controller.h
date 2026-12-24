#pragma once
#include <string>
#include <vector>

#include "echoread/message_queue.h"

namespace echoread {

enum class PlayerState { Idle, Playing, Paused };

// One unit of work handed to the speech engine.
struct PlayEvent {
    enum class Kind { Speak, Done };
    Kind kind = Kind::Done;
    std::string text;           // cleaned text to speak (Kind::Speak)
    long long message_id = 0;
    int sentence_index = 0;     // 0-based index inside the message
    int sentence_count = 0;
    int playlist_position = 0;  // 0-based index inside the playlist
    int playlist_size = 0;
};

// Playback state machine. Owns the current playlist (a list of message ids),
// the sentence chunks of the current message, and player settings.
//
// Threading model: every public method is safe to call from any thread.
// The Java/Kotlin layer pulls events with take_event() after each command
// and after the TTS engine reports completion (on_chunk_done).
class PlayerController {
public:
    // spec §5.5: reading speed 0.5x .. 2.0x
    static constexpr float kMinSpeed = 0.5f;
    static constexpr float kMaxSpeed = 2.0f;

    explicit PlayerController(MessageQueue& queue);

    // --- library -------------------------------------------------------
    // Adds a message to the queue. Returns the stored id.
    long long enqueue(const Message& m);
    size_t queued_count() const;
    size_t unread_count() const;

    // --- playback commands ---------------------------------------------
    // Reads exactly one message.
    bool play_message(long long id);
    // Reads the given message and everything after it (optionally filtered
    // to one app / chat). Empty app = all chats.
    bool read_from(long long id, const std::string& app = "");
    // Reads every unread message, oldest first.
    bool read_from_first_unread();
    bool pause();
    bool resume();
    bool stop();
    // direction: +1 forward, -1 backward.
    bool skip_sentence(int direction);
    bool skip_message(int direction);

    // --- settings -------------------------------------------------------
    void set_speed(float s);
    float speed() const;
    void set_voice(std::string voice);
    const std::string& voice() const;

    // --- engine callbacks / output --------------------------------------
    // Called by the speech engine when the current utterance finished.
    void on_chunk_done();
    // Drops all queued messages and stops playback.
    void clear_queue();
    // Message ids marked read during playback since the last call to this
    // method (the Java layer persists them to SQLite).
    std::vector<long long> take_read_log();
    // Marks a message read outside of playback (e.g. the user saw it in the
    // source chat app). Logs it for persistence. Returns true if it existed.
    bool mark_read_now(long long id);
    // Pops the next pending event. Returns false when nothing is pending.
    bool take_event(PlayEvent& out);

    PlayerState state() const;
    long long current_message_id() const;
    int sentence_index() const;
    int sentence_count() const;
    int playlist_position() const;
    int playlist_size() const;
    std::string state_json() const;

private:
    bool start_playlist(std::vector<long long> ids);
    // Loads the message at pos_ (skipping empty ones). Returns false when
    // the playlist is exhausted.
    bool load_current();
    void emit_speak();
    void finish();
    static const char* state_name(PlayerState s);

    MessageQueue& queue_;
    mutable std::mutex mu_;

    PlayerState state_ = PlayerState::Idle;
    std::vector<long long> playlist_;
    size_t pos_ = 0;
    std::vector<std::string> chunks_;
    size_t chunk_idx_ = 0;
    long long current_id_ = 0;

    float speed_ = 1.0f;
    std::string voice_;

    PlayEvent pending_;
    bool has_pending_ = false;
    std::vector<long long> read_log_;
};

} // namespace echoread