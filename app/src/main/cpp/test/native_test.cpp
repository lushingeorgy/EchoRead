// Native unit tests for the EchoRead C++ core.
// Desktop-buildable (MSVC / clang / gcc) — no Android dependencies.
// Compile with the four src/*.cpp files (NOT jni_bridge.cpp).
#include <cstdio>
#include <string>
#include <thread>
#include <vector>

#include "echoread/message.h"
#include "echoread/message_queue.h"
#include "echoread/player_controller.h"
#include "echoread/sentence_splitter.h"
#include "echoread/text_processor.h"

using namespace echoread;

static int g_passed = 0;
static int g_failed = 0;

#define CHECK(cond)                                                            \
    do {                                                                       \
        if (cond) { g_passed++; }                                             \
        else {                                                                 \
            g_failed++;                                                        \
            printf("  FAIL %s:%d  %s\n", __FILE__, __LINE__, #cond);          \
        }                                                                      \
    } while (0)

#define CHECK_EQ(a, b)                                                         \
    do {                                                                       \
        auto _a = (a);                                                         \
        auto _b = (b);                                                         \
        if (_a == _b) { g_passed++; }                                         \
        else {                                                                 \
            g_failed++;                                                        \
            printf("  FAIL %s:%d  %s == %s\n", __FILE__, __LINE__, #a, #b);   \
        }                                                                      \
    } while (0)

static Message msg(const std::string& app, const std::string& text, bool read = false) {
    Message m;
    m.app = app;
    m.appName = app;
    m.sender = "Sender";
    m.text = text;
    m.read = read;
    m.timestamp = 1700000000;
    return m;
}

// ---------------------------------------------------------------- sanitize --
static void test_sanitize() {
    printf("test_sanitize\n");
    CHECK_EQ(sanitize_for_tts("See https://example.com/a.b?c=d ok"), std::string("See link ok"));
    CHECK_EQ(sanitize_for_tts("www.foo.com bar"), std::string("link bar"));
    CHECK(sanitize_for_tts("Hi \xF0\x9F\x91\x8B there") == "Hi there");  // waving hand emoji
    CHECK_EQ(sanitize_for_tts("Tom & Jerry"), std::string("Tom and Jerry"));
    CHECK_EQ(sanitize_for_tts("50% off"), std::string("50 percent off"));
    CHECK_EQ(sanitize_for_tts("<3 pizza"), std::string("love pizza"));
    CHECK_EQ(sanitize_for_tts("mail me at bob@x.com"), std::string("mail me at bob at x.com"));
    CHECK_EQ(sanitize_for_tts("**bold** _it_ `code`"), std::string("bold it code"));
    CHECK_EQ(sanitize_for_tts("a\nb", true), std::string("a\nb"));
    CHECK_EQ(sanitize_for_tts("a\nb", false), std::string("a b"));
    CHECK_EQ(sanitize_for_tts("  lots   of   space  "), std::string("lots of space"));
    CHECK_EQ(sanitize_for_tts(""), std::string(""));
    // non-ASCII letters survive (Cyrillic)
    CHECK(sanitize_for_tts("\xd0\x9f\xd1\x80\xd0\xb8\xd0\xb2\xd0\xb5\xd1\x82") ==
          "\xd0\x9f\xd1\x80\xd0\xb8\xd0\xb2\xd0\xb5\xd1\x82");
}

// ------------------------------------------------------------------ splitter --
static void test_split_sentences() {
    printf("test_split_sentences\n");
    {
        auto v = split_sentences("Hello world. How are you? Fine!");
        CHECK_EQ(v.size(), (size_t)3);
        CHECK_EQ(v[0], std::string("Hello world."));
        CHECK_EQ(v[1], std::string("How are you?"));
        CHECK_EQ(v[2], std::string("Fine!"));
    }
    {
        auto v = split_sentences("Dr. Smith is here. He left.");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK(v[0].find("Dr. Smith") != std::string::npos);
    }
    {
        auto v = split_sentences("Pi is 3.14 ok");
        CHECK_EQ(v.size(), (size_t)1);
    }
    {
        auto v = split_sentences("Line one\nLine two\n");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK_EQ(v[0], std::string("Line one"));
        CHECK_EQ(v[1], std::string("Line two"));
    }
    {
        auto v = split_sentences("Hey \xF0\x9F\x91\x8B how are you? Doing great!");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK_EQ(v[0], std::string("Hey how are you?"));
    }
    {
        auto v = split_sentences("Look https://x.com/a.b then. Bye!");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK(v[0].find("link") != std::string::npos);
        CHECK(v[0].find("x.com") == std::string::npos);
    }
    {
        auto v = split_sentences("Use e.g. milk. And bread.");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK(v[0].find("e.g.") != std::string::npos);
    }
    {
        auto v = split_sentences("Really?! Yes.");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK_EQ(v[0], std::string("Really?!"));
    }
    {
        // lowercase after period does NOT split
        auto v = split_sentences("Wait. what happened");
        CHECK_EQ(v.size(), (size_t)1);
    }
    {
        // Cyrillic: uppercase after terminator splits
        auto v = split_sentences("\xd0\x9f\xd1\x80\xd0\xb8\xd0\xb2\xd0\xb5\xd1\x82! "
                                 "\xd0\x9a\xd0\xb0\xd0\xba \xd0\xb4\xd0\xb5\xd0\xbb"
                                 "? \xd0\x9e\xd1\x82\xd0\xbb\xd0\xb8\xd1\x87\xd0"
                                 "\xbd\xd0\xbe.");
        CHECK_EQ(v.size(), (size_t)3);
    }
    {
        // long comma run gets weak-split
        std::string long_run = "alpha, beta, gamma, delta";
        while (long_run.size() < 400) long_run += ", epsilon zeta eta theta iota";
        auto v = split_sentences(long_run);
        CHECK(v.size() > 1);
        for (const auto& c : v) CHECK(c.size() < 300);
    }
    {
        auto v = split_sentences("   ");
        CHECK_EQ(v.size(), (size_t)0);
    }
}

// --------------------------------------------------------------------- queue --
static void test_queue() {
    printf("test_queue\n");
    MessageQueue q;
    long long a = q.add(msg("wa", "First."));
    long long b = q.add(msg("wa", "Second."));
    long long c = q.add(msg("tg", "Third."));
    CHECK_EQ(a, (long long)1);
    CHECK_EQ(b, (long long)2);
    CHECK_EQ(c, (long long)3);
    CHECK_EQ(q.size(), (size_t)3);
    CHECK(q.contains(a));
    CHECK(!q.contains(999));

    auto snap = q.snapshot();
    CHECK_EQ(snap.size(), (size_t)3);
    CHECK_EQ(snap[1].text, std::string("Second."));

    auto unread = q.unread_ids();
    CHECK_EQ(unread.size(), (size_t)3);

    CHECK(q.mark_read(a));
    unread = q.unread_ids();
    CHECK_EQ(unread.size(), (size_t)2);
    CHECK_EQ(unread[0], b);

    size_t marked = q.mark_read_from(b);
    CHECK_EQ(marked, (size_t)2);
    CHECK_EQ(q.unread_count(), (size_t)0);

    // app-filtered playlist
    MessageQueue q2;
    q2.add(msg("wa", "W1."));
    q2.add(msg("wa", "W2."));
    q2.add(msg("tg", "T1."));
    auto ids = q2.ids_from(1, "wa");
    CHECK_EQ(ids.size(), (size_t)2);
    CHECK_EQ(ids[0], (long long)1);
    CHECK_EQ(ids[1], (long long)2);
    auto all = q2.ids_from(2, "");
    CHECK_EQ(all.size(), (size_t)2);  // 2 and 3

    // upsert keeps position and size
    Message m = msg("wa", "Updated.");
    m.id = b;
    q2.add(m);
    CHECK_EQ(q2.size(), (size_t)3);
    CHECK_EQ(q2.get(b).value().text, std::string("Updated."));

    q2.clear();
    CHECK(q2.empty());
}

// ---------------------------------------------------------------- controller --
static void drain(PlayEvent& ev, PlayerController& c) {
    // convenience: assert an event is available and take it
    CHECK(c.take_event(ev));
}

static void test_controller_single_message() {
    printf("test_controller_single_message\n");
    MessageQueue q;
    PlayerController c(q);
    long long id = c.enqueue(msg("wa", "Hello there. General kenobi!"));

    CHECK(c.play_message(id));
    CHECK(c.state() == PlayerState::Playing);

    PlayEvent ev;
    drain(ev, c);
    CHECK(ev.kind == PlayEvent::Kind::Speak);
    CHECK_EQ(ev.text, std::string("Hello there."));
    CHECK_EQ(ev.sentence_index, 0);
    CHECK_EQ(ev.sentence_count, 2);
    CHECK_EQ(ev.message_id, id);

    c.on_chunk_done();
    drain(ev, c);
    CHECK(ev.kind == PlayEvent::Kind::Speak);
    CHECK_EQ(ev.text, std::string("General kenobi!"));
    CHECK_EQ(ev.sentence_index, 1);

    c.on_chunk_done();
    drain(ev, c);
    CHECK(ev.kind == PlayEvent::Kind::Done);
    CHECK(c.state() == PlayerState::Idle);
    // fully spoken -> marked read
    CHECK(q.get(id).value().read);
}

static void test_controller_unread_flow() {
    printf("test_controller_unread_flow\n");
    MessageQueue q;
    PlayerController c(q);
    c.enqueue(msg("wa", "Read one.", true));   // already read
    long long u1 = c.enqueue(msg("wa", "Unread A. Second part."));
    long long u2 = c.enqueue(msg("tg", "Unread B!"));

    CHECK(c.read_from_first_unread());
    CHECK_EQ(c.playlist_size(), 2);

    PlayEvent ev;
    int speaks = 0;
    bool saw_u1 = false, saw_u2 = false;
    while (c.take_event(ev)) {
        if (ev.kind == PlayEvent::Kind::Done) break;
        speaks++;
        if (ev.message_id == u1) saw_u1 = true;
        if (ev.message_id == u2) saw_u2 = true;
        c.on_chunk_done();  // simulate the engine finishing the utterance
    }
    CHECK_EQ(speaks, 3);  // 2 sentences in u1 + 1 in u2
    CHECK(saw_u1 && saw_u2);
    CHECK(c.state() == PlayerState::Idle);
    CHECK_EQ(c.unread_count(), (size_t)0);
    CHECK(!c.take_event(ev));  // queue drained
}

static void test_pause_resume() {
    printf("test_pause_resume\n");
    MessageQueue q;
    PlayerController c(q);
    long long id = c.enqueue(msg("wa", "One. Two."));
    CHECK(c.play_message(id));

    PlayEvent ev;
    drain(ev, c);  // "One."

    CHECK(c.pause());
    CHECK(c.state() == PlayerState::Paused);
    CHECK(!c.pause());  // already paused

    CHECK(c.resume());
    CHECK(c.state() == PlayerState::Playing);
    drain(ev, c);  // resumes current sentence from the start
    CHECK(ev.kind == PlayEvent::Kind::Speak);
    CHECK_EQ(ev.text, std::string("One."));
}

static void test_skip_sentence() {
    printf("test_skip_sentence\n");
    MessageQueue q;
    PlayerController c(q);
    long long m1 = c.enqueue(msg("wa", "A. B. C."));
    long long m2 = c.enqueue(msg("wa", "D. E."));
    CHECK(c.read_from(m1));  // playlist: m1 then m2

    PlayEvent ev;
    drain(ev, c);  // A (idx 0)
    CHECK(c.skip_sentence(+1));
    drain(ev, c);
    CHECK_EQ(ev.text, std::string("B."));
    CHECK_EQ(ev.sentence_index, 1);

    CHECK(c.skip_sentence(+1));
    drain(ev, c);
    CHECK_EQ(ev.text, std::string("C."));

    // skipping past the end moves to the next message
    CHECK(c.skip_sentence(+1));
    drain(ev, c);
    CHECK_EQ(ev.message_id, m2);
    CHECK_EQ(ev.text, std::string("D."));
    CHECK_EQ(ev.sentence_index, 0);

    // backward from first sentence of a message is clamped
    CHECK(!c.skip_sentence(-1));
    CHECK(c.skip_sentence(+1));  // to E
    drain(ev, c);
    CHECK_EQ(ev.text, std::string("E."));
    CHECK(c.skip_sentence(-1));  // back to D
    drain(ev, c);
    CHECK_EQ(ev.text, std::string("D."));
}

static void test_skip_message() {
    printf("test_skip_message\n");
    MessageQueue q;
    PlayerController c(q);
    long long m1 = c.enqueue(msg("wa", "M1."));
    long long m2 = c.enqueue(msg("wa", "M2."));
    CHECK(c.read_from(m1));  // playlist: m1 then m2

    PlayEvent ev;
    drain(ev, c);
    CHECK(c.skip_message(+1));
    drain(ev, c);
    CHECK_EQ(ev.message_id, m2);

    // skipping past the last message finishes playback
    CHECK(c.skip_message(+1));
    drain(ev, c);
    CHECK(ev.kind == PlayEvent::Kind::Done);
    CHECK(c.state() == PlayerState::Idle);

    CHECK(!c.skip_message(-1));  // idle
    CHECK(!c.skip_message(+1));
}

static void test_settings() {
    printf("test_settings\n");
    MessageQueue q;
    PlayerController c(q);
    c.set_speed(9.0f);
    CHECK(c.speed() == 3.0f);
    c.set_speed(0.01f);
    CHECK(c.speed() == 0.5f);
    c.set_speed(1.4f);
    CHECK(c.speed() == 1.4f);
    c.set_voice("en-us-x-td#local");
    CHECK_EQ(c.voice(), std::string("en-us-x-td#local"));
}

static void test_empty_message_handling() {
    printf("test_empty_message_handling\n");
    MessageQueue q;
    PlayerController c(q);
    long long empty = c.enqueue(msg("wa", ""));
    CHECK(c.play_message(empty));
    PlayEvent ev;
    drain(ev, c);
    CHECK(ev.kind == PlayEvent::Kind::Done);  // nothing to say
    CHECK(c.state() == PlayerState::Idle);

    // empty message in the middle of a playlist is skipped
    long long e2 = c.enqueue(msg("wa", ""));
    long long good = c.enqueue(msg("wa", "Hi."));
    CHECK(c.read_from(e2, ""));
    drain(ev, c);
    CHECK(ev.kind == PlayEvent::Kind::Speak);
    CHECK_EQ(ev.message_id, good);
}

static void test_read_from_app_filter() {
    printf("test_read_from_app_filter\n");
    MessageQueue q;
    PlayerController c(q);
    c.enqueue(msg("wa", "W1."));
    long long w2 = c.enqueue(msg("wa", "W2."));
    c.enqueue(msg("tg", "T1."));
    CHECK(c.read_from(w2, "wa"));  // only WhatsApp messages from w2 on
    CHECK_EQ(c.playlist_size(), 1);
    PlayEvent ev;
    drain(ev, c);
    CHECK_EQ(ev.text, std::string("W2."));
}

static void test_state_json() {
    printf("test_state_json\n");
    MessageQueue q;
    PlayerController c(q);
    long long id = c.enqueue(msg("wa", "Hello."));
    c.play_message(id);
    std::string j = c.state_json();
    CHECK(j.find("\"state\":\"playing\"") != std::string::npos);
    CHECK(j.find("\"messageId\":") != std::string::npos);
    CHECK(j.find("\"sentenceCount\":1") != std::string::npos);
    CHECK(j.find("\"unreadCount\":1") != std::string::npos);
    // JSON string with quotes must be escaped properly
    MessageQueue q2;
    PlayerController c2(q2);
    long long id2 = c2.enqueue(msg("wa", "He said \"hi\"."));
    c2.play_message(id2);
    PlayEvent ev;
    c2.take_event(ev);
    CHECK(ev.text.find('"') != std::string::npos);  // quotes kept in text
}

static void test_clear_queue() {
    printf("test_clear_queue\n");
    MessageQueue q;
    PlayerController c(q);
    c.enqueue(msg("wa", "One."));
    c.enqueue(msg("wa", "Two."));
    CHECK_EQ(c.queued_count(), (size_t)2);
    c.clear_queue();
    CHECK_EQ(c.queued_count(), (size_t)0);
    CHECK(c.state() == PlayerState::Idle);
    // reading from a cleared queue fails
    CHECK(!c.read_from_first_unread());
}

static void test_read_log() {
    printf("test_read_log\n");
    MessageQueue q;
    PlayerController c(q);
    long long id = c.enqueue(msg("wa", "One. Two."));
    CHECK(c.play_message(id));
    PlayEvent ev;
    while (c.take_event(ev)) {
        if (ev.kind == PlayEvent::Kind::Done) break;
        c.on_chunk_done();
    }
    auto log = c.take_read_log();
    CHECK_EQ(log.size(), (size_t)1);
    CHECK_EQ(log[0], id);
    // The log is consumed: a second take is empty.
    CHECK(c.take_read_log().empty());
    // Unread message is now marked read in the queue as well.
    CHECK(q.get(id).value().read);
}

static void test_mark_read_now() {
    printf("test_mark_read_now\n");
    MessageQueue q;
    PlayerController c(q);
    long long id = c.enqueue(msg("wa", "Hi.", false));
    // External mark-read while idle (user saw the message in the chat app).
    CHECK(c.mark_read_now(id));
    CHECK(q.get(id).value().read);
    auto log = c.take_read_log();
    CHECK_EQ(log.size(), (size_t)1);
    CHECK_EQ(log[0], id);
    CHECK(!c.read_from_first_unread());  // nothing unread left
    CHECK(!c.mark_read_now(99999));      // unknown id
}

static void test_concurrency_smoke() {
    printf("test_concurrency_smoke\n");
    MessageQueue q;
    PlayerController c(q);
    std::thread producer1([&]() {
        for (int i = 0; i < 500; i++) c.enqueue(msg("wa", "P1 " + std::to_string(i) + "."));
    });
    std::thread producer2([&]() {
        for (int i = 0; i < 500; i++) c.enqueue(msg("tg", "P2 " + std::to_string(i) + "."));
    });
    std::thread reader([&]() {
        for (int i = 0; i < 500; i++) (void)c.state_json();
    });
    producer1.join();
    producer2.join();
    reader.join();
    CHECK_EQ(c.queued_count(), (size_t)1000);
}

int main() {
    // Unbuffered stdout: a crash must not swallow the test progress output.
    setvbuf(stdout, nullptr, _IONBF, 0);
    test_sanitize();
    test_split_sentences();
    test_queue();
    test_controller_single_message();
    test_controller_unread_flow();
    test_pause_resume();
    test_skip_sentence();
    test_skip_message();
    test_settings();
    test_empty_message_handling();
    test_read_from_app_filter();
    test_state_json();
    test_clear_queue();
    test_read_log();
    test_mark_read_now();
    test_concurrency_smoke();

    printf("\n%d passed, %d failed\n", g_passed, g_failed);
    return g_failed == 0 ? 0 : 1;
}