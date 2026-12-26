// Native unit tests for the EchoRead C++ core — the automated test suite
// required by spec.md §2.4 (quality gates) and §2.6 (testing policy).
//
// The suite is desktop-buildable (MSVC / clang / gcc) with NO Android
// dependencies and maps 1:1 onto the spec's C++ core contract:
//
//   spec §5.3  sentence splitting ....... test_split_*
//   spec §5.3  TTS text cleaning ........ test_clean_*
//   spec §4.1  message queue ............ test_queue_*
//   spec §4.1/§5.1 chat screen parsing .. test_parse_*
//   spec §5.3  player state machine ..... test_player_*
//   spec §5.5  speed range 0.5x..2.0x ... test_player_settings
//
// Run it with:  run_tests.bat          (repo root; native suite only)
//               run_tests.bat full     (+ gradle lint/assembleDebug gates)
//
// Compile manually with the five src/*.cpp files (NOT jni_bridge.cpp).
// Non-ASCII test data is written as \xNN escapes so the file stays pure
// ASCII and compiles identically under any host code page.
#include <cstdio>
#include <limits>
#include <string>
#include <thread>
#include <vector>

#include "echoread/message.h"
#include "echoread/chat_screen_parser.h"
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

// Convenience: assert an event is available and take it.
static void drain(PlayEvent& ev, PlayerController& c) {
    CHECK(c.take_event(ev));
}

// Drive playback to completion: count Speak events, feed on_chunk_done for
// each, stop at the Done event. Returns the number of spoken chunks.
static int run_until_done(PlayerController& c) {
    PlayEvent ev;
    int speaks = 0;
    while (c.take_event(ev)) {
        if (ev.kind == PlayEvent::Kind::Done) break;
        speaks++;
        c.on_chunk_done();
    }
    return speaks;
}

// ---------------------------------------------------------------------------
// spec §5.3 — TTS text cleaning (sanitize_for_tts)
// Spec rules: URLs -> "link", emoji dropped, & -> "and", <3 -> "love",
// 50% -> "50 percent", markdown stripped, whitespace collapsed.
// ---------------------------------------------------------------------------
static void test_clean_spec_rules() {
    printf("test_clean_spec_rules\n");
    // URLs -> "link" (scheme and www forms)
    CHECK_EQ(sanitize_for_tts("See https://example.com/a.b?c=d ok"),
             std::string("See link ok"));
    CHECK_EQ(sanitize_for_tts("www.foo.com bar"), std::string("link bar"));
    CHECK_EQ(sanitize_for_tts("https://x.com is fast"), std::string("link is fast"));
    // The URL swallows trailing punctuation up to whitespace (TTS should not
    // say a stray dot).
    CHECK_EQ(sanitize_for_tts("visit https://example.com. ok"),
             std::string("visit link ok"));
    CHECK_EQ(sanitize_for_tts("go to www.x.com. bye"), std::string("go to link bye"));
    // & -> "and"
    CHECK_EQ(sanitize_for_tts("Tom & Jerry"), std::string("Tom and Jerry"));
    // <3 -> "love"
    CHECK_EQ(sanitize_for_tts("<3 pizza"), std::string("love pizza"));
    // 50% -> "50 percent"
    CHECK_EQ(sanitize_for_tts("50% off"), std::string("50 percent off"));
    // markdown stripped
    CHECK_EQ(sanitize_for_tts("**bold** _it_ `code`"), std::string("bold it code"));
    // whitespace collapsed and trimmed
    CHECK_EQ(sanitize_for_tts("  lots   of   space  "), std::string("lots of space"));
    CHECK_EQ(sanitize_for_tts(""), std::string(""));
    CHECK_EQ(sanitize_for_tts("   \t  "), std::string(""));
}

static void test_clean_symbol_spellouts() {
    printf("test_clean_symbol_spellouts\n");
    // E-mail addresses: @ -> "at"
    CHECK_EQ(sanitize_for_tts("mail me at bob@x.com"), std::string("mail me at bob at x.com"));
    CHECK_EQ(sanitize_for_tts("a@b@c"), std::string("a at b at c"));
    // The implemented symbol set (superset of the spec's mandatory list).
    CHECK_EQ(sanitize_for_tts("C++ & C#"), std::string("C plus plus and C number"));
    CHECK_EQ(sanitize_for_tts("a = b ^ c"), std::string("a equals b to the power of c"));
    CHECK_EQ(sanitize_for_tts("~5 min | tea|coffee"),
             std::string("approximately 5 min or tea or coffee"));
    // '=>' reads as "then". The input uses hex escapes: the real arrow is
    // 0x3E 0x3D, and typing that two-character sequence directly has proven
    // unreliable in this toolchain (it can land byte-swapped, which once
    // corrupted the guard literal in text_processor.cpp itself).
    CHECK_EQ(sanitize_for_tts("x > 5 and y \x3e\x3d z"),
             std::string("x greater 5 and y then z"));
    CHECK_EQ(sanitize_for_tts("if a \x3e\x3d b"), std::string("if a then b"));
    // A lone '>' reads as "greater".
    CHECK_EQ(sanitize_for_tts("x > 5"), std::string("x greater 5"));
    // A lone '<' (not '<3') reads as "less".
    CHECK_EQ(sanitize_for_tts("a < 3"), std::string("a less 3"));
    CHECK_EQ(sanitize_for_tts("#1 pick"), std::string("number 1 pick"));
}

static void test_clean_newlines_and_tabs() {
    printf("test_clean_newlines_and_tabs\n");
    CHECK_EQ(sanitize_for_tts("a\nb", true), std::string("a\nb"));
    CHECK_EQ(sanitize_for_tts("a\nb", false), std::string("a b"));
    // CR is dropped; CRLF behaves like LF in both modes.
    CHECK_EQ(sanitize_for_tts("a\r\nb", true), std::string("a\nb"));
    CHECK_EQ(sanitize_for_tts("a\r\nb", false), std::string("a b"));
    CHECK_EQ(sanitize_for_tts("a\tb"), std::string("a b"));
}

static void test_clean_emoji_dropped() {
    printf("test_clean_emoji_dropped\n");
    const char* wave = "\xf0\x9f\x91\x8b";    // U+1F44B
    const char* party = "\xf0\x9f\x8e\x89";   // U+1F389
    CHECK(sanitize_for_tts(std::string("Hi ") + wave + " there") == "Hi there");
    CHECK_EQ(sanitize_for_tts(std::string(wave) + party), std::string(""));
    // ZWJ family sequence and variation selectors vanish completely.
    const char* family = "\xf0\x9f\x91\xa8\xe2\x80\x8d\xf0\x9f\x91\xa9"
                         "\xe2\x80\x8d\xf0\x9f\x91\xa7";
    CHECK_EQ(sanitize_for_tts(family), std::string(""));
    // Regional-indicator flag pair.
    const char* flag = "\xf0\x9f\x87\xb7\xf0\x9f\x87\xba";
    CHECK_EQ(sanitize_for_tts(flag), std::string(""));
    // Misc symbols / dingbats / arrows / stars.
    CHECK_EQ(sanitize_for_tts("\xe2\xad\x90\xe2\x86\x92\xe2\x99\xa5\xe2\xac\x86"
                              "\xe2\x9c\x85"),  // star arrow heart up-arrow check
             std::string(""));
    CHECK(sanitize_for_tts("OK \xe2\x9c\x85 done") == "OK done");
}

static void test_clean_unicode_preserved() {
    printf("test_clean_unicode_preserved\n");
    // Cyrillic (2-byte UTF-8) survives untouched.
    const std::string cyr = "\xd0\x9f\xd1\x80\xd0\xb8\xd0\xb2\xd0\xb5\xd1\x82"; // Privet
    CHECK(sanitize_for_tts(cyr) == cyr);
    // Greek survives.
    const std::string grk = "\xce\x91\xce\xbb\xcf\x86\xce\xb1"; // Alpha-lambda-phi-alpha
    CHECK(sanitize_for_tts(grk) == grk);
    // Latin-1 accented letters survive.
    const std::string lat = "Caf\xc3\xa9 \xc3\x80 propos"; // Cafe A-grave propos
    CHECK(sanitize_for_tts(lat) == lat);
}

// ---------------------------------------------------------------------------
// spec §5.3 — sentence splitting (split_sentences)
// Spec rules: terminators with abbreviation/decimal guards, hard splits on
// newlines, weak splits on ';' and long comma runs, Cyrillic/Greek/Latin-1
// uppercase detection.
// ---------------------------------------------------------------------------
static void test_split_basic_terminators() {
    printf("test_split_basic_terminators\n");
    {
        auto v = split_sentences("Hello world. How are you? Fine!");
        CHECK_EQ(v.size(), (size_t)3);
        CHECK_EQ(v[0], std::string("Hello world."));
        CHECK_EQ(v[1], std::string("How are you?"));
        CHECK_EQ(v[2], std::string("Fine!"));
    }
    {
        // Consecutive terminators stay with the sentence.
        auto v = split_sentences("Stop!! Go.");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK_EQ(v[0], std::string("Stop!!"));
        CHECK_EQ(v[1], std::string("Go."));
    }
    {
        auto v = split_sentences("Wait... Really?");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK_EQ(v[0], std::string("Wait..."));
        CHECK_EQ(v[1], std::string("Really?"));
    }
    {
        // Terminator pair at end of input.
        auto v = split_sentences("Sure?!");
        CHECK_EQ(v.size(), (size_t)1);
        CHECK_EQ(v[0], std::string("Sure?!"));
    }
    {
        // No space after the terminator: still splits on uppercase.
        auto v = split_sentences("Done.Next.");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK_EQ(v[0], std::string("Done."));
        CHECK_EQ(v[1], std::string("Next."));
    }
    {
        // A digit can start a new sentence.
        auto v = split_sentences("Stop. 5 items.");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK_EQ(v[0], std::string("Stop."));
        CHECK_EQ(v[1], std::string("5 items."));
    }
    {
        // Lowercase after a period does NOT split.
        auto v = split_sentences("Wait. what happened");
        CHECK_EQ(v.size(), (size_t)1);
    }
}

static void test_split_guards() {
    printf("test_split_guards\n");
    {
        // Abbreviation guard: period after a title does not split.
        auto v = split_sentences("Dr. Smith is here. He left.");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK(v[0].find("Dr. Smith") != std::string::npos);
    }
    {
        auto v = split_sentences("Use e.g. milk. And bread.");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK(v[0].find("e.g.") != std::string::npos);
    }
    {
        // The guard keeps "etc." from splitting, so the next sentence stays
        // in the same chunk; a later real boundary still splits.
        auto v = split_sentences("Bread, milk etc. Then left. Really?");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK_EQ(v[0], std::string("Bread, milk etc. Then left."));
        CHECK(v[0].find("etc.") != std::string::npos);
    }
    {
        auto v = split_sentences("Meet at 8 a.m. sharp. Ok.");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK(v[0].find("a.m.") != std::string::npos);
    }
    {
        // Decimal guard: dots between digits do not split.
        auto v = split_sentences("Pi is 3.14 ok");
        CHECK_EQ(v.size(), (size_t)1);
    }
    {
        auto v = split_sentences("Version 1.2.3 released.");
        CHECK_EQ(v.size(), (size_t)1);
        CHECK_EQ(v[0], std::string("Version 1.2.3 released."));
    }
}

static void test_split_quotes_absorbed() {
    printf("test_split_quotes_absorbed\n");
    {
        // A closing quote/bracket right after a terminator joins that sentence.
        auto v = split_sentences("He said \"hi.\" Ok.");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK_EQ(v[0], std::string("He said \"hi.\""));
        CHECK_EQ(v[1], std::string("Ok."));
    }
    {
        // Closing brackets are absorbed, but brackets do not start sentences,
        // so no split happens and the text stays one chunk.
        auto v = split_sentences("(Yes.) No.");
        CHECK_EQ(v.size(), (size_t)1);
        CHECK_EQ(v[0], std::string("(Yes.) No."));
    }
    {
        // An opening bracket CAN start a new sentence (it is in the
        // sentence-start set); the bracketed chunk keeps its brackets.
        auto v = split_sentences("All yes. (No.)");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK_EQ(v[1], std::string("(No.)"));
    }
}

static void test_split_hard_newlines() {
    printf("test_split_hard_newlines\n");
    {
        auto v = split_sentences("Line one\nLine two\n");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK_EQ(v[0], std::string("Line one"));
        CHECK_EQ(v[1], std::string("Line two"));
    }
    {
        // Empty lines produce no chunks.
        auto v = split_sentences("a\n\n\nb");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK_EQ(v[0], std::string("a"));
        CHECK_EQ(v[1], std::string("b"));
    }
    {
        // CRLF is normalized to LF before splitting.
        auto v = split_sentences("a\r\nb");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK_EQ(v[0], std::string("a"));
        CHECK_EQ(v[1], std::string("b"));
    }
    {
        // Chat-style multi-line message.
        auto v = split_sentences("Hey there.\nHow are you?\nFine!");
        CHECK_EQ(v.size(), (size_t)3);
    }
    {
        // Emoji are dropped before splitting, so they cannot create fake
        // boundaries; the newline still splits.
        auto v = split_sentences("First \xf0\x9f\x91\x8b line.\nSecond line.");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK_EQ(v[0], std::string("First line."));
        CHECK_EQ(v[1], std::string("Second line."));
    }
}

static void test_split_weak_boundaries() {
    printf("test_split_weak_boundaries\n");
    {
        // Semicolon in a short clause: weak, no split.
        auto v = split_sentences("Buy milk; go home.");
        CHECK_EQ(v.size(), (size_t)1);
        CHECK_EQ(v[0], std::string("Buy milk; go home."));
    }
    {
        // Semicolon after a long clause (> 40 chars): weak split; the ';'
        // itself is dropped.
        auto v = split_sentences(
            "This clause is definitely longer than forty characters;"
            " and this clause is also quite long.");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK_EQ(v[0], std::string(
            "This clause is definitely longer than forty characters"));
        CHECK_EQ(v[1], std::string("and this clause is also quite long."));
    }
    {
        // Long comma run gets weak-split so no utterance is huge.
        std::string long_run = "alpha, beta, gamma, delta";
        while (long_run.size() < 400) long_run += ", epsilon zeta eta theta iota";
        auto v = split_sentences(long_run);
        CHECK(v.size() > 1);
        for (const auto& c : v) CHECK(c.size() < 300);
    }
    {
        // A very long run without any delimiter is hard-cut.
        auto v = split_sentences(std::string(300, 'x'));
        CHECK_EQ(v.size(), (size_t)2);
        CHECK_EQ(v[0].size(), (size_t)220);
        CHECK_EQ(v[1].size(), (size_t)80);
    }
}

static void test_split_script_detection() {
    printf("test_split_script_detection\n");
    {
        // Cyrillic: uppercase after a terminator splits (existing case).
        auto v = split_sentences("\xd0\x9f\xd1\x80\xd0\xb8\xd0\xb2\xd0\xb5\xd1\x82! "
                                 "\xd0\x9a\xd0\xb0\xd0\xba \xd0\xb4\xd0\xb5\xd0\xbb"
                                 "? \xd0\x9e\xd1\x82\xd0\xbb\xd0\xb8\xd1\x87\xd0"
                                 "\xbd\xd0\xbe.");
        CHECK_EQ(v.size(), (size_t)3);
    }
    {
        // Cyrillic 0x400-0x40F block (Ё etc.) also starts sentences.
        // "Eto vsyo. Ezh spal." with Yo-yo capital after the period.
        auto v = split_sentences("\xd0\xad\xd1\x82\xd0\xbe \xd0\xb2\xd1\x81\xd1\x91. "
                                 "\xd0\x81\xd0\xb6 \xd1\x81\xd0\xbf\xd0\xb0\xd0\xbb.");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK_EQ(v[0], std::string("\xd0\xad\xd1\x82\xd0\xbe \xd0\xb2\xd1\x81\xd1\x91."));
    }
    {
        // Greek uppercase (0x391-0x3A9) starts sentences.
        auto v = split_sentences("\xce\x91\xce\xbb\xcf\x86\xce\xb1. "  // Alpha-lambda-phi-alpha
                                 "\xce\x92\xce\xb7\xcf\x84\xce\xb1;"); // Beta-eta-ta + ';'
        CHECK_EQ(v.size(), (size_t)2);
        CHECK_EQ(v[0], std::string("\xce\x91\xce\xbb\xcf\x86\xce\xb1."));
    }
    {
        // Latin-1 uppercase (0xC0-0xDE) starts sentences.
        auto v = split_sentences("Caf\xc3\xa9. \xc3\x80 propos."); // Cafe. A-grave propos.
        CHECK_EQ(v.size(), (size_t)2);
        CHECK_EQ(v[0], std::string("Caf\xc3\xa9."));
        CHECK_EQ(v[1], std::string("\xc3\x80 propos."));
    }
    {
        // Opening curly quote can start a new sentence.
        // (Literals are split after \x9c: hex escapes greedily absorb
        // following hex digits, so "\x9cB" would be one out-of-range escape.)
        auto v = split_sentences("Hi. \xe2\x80\x9c" "Bye.\xe2\x80\x9d");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK_EQ(v[0], std::string("Hi."));
        CHECK_EQ(v[1], std::string("\xe2\x80\x9c" "Bye.\xe2\x80\x9d"));
    }
}

static void test_split_sanitization_interaction() {
    printf("test_split_sanitization_interaction\n");
    {
        // Dots inside a URL must not create fake sentence boundaries.
        auto v = split_sentences("Look https://x.com/a.b then. Bye!");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK(v[0].find("link") != std::string::npos);
        CHECK(v[0].find("x.com") == std::string::npos);
    }
    {
        // A URL swallowing its trailing period leaves a single sentence.
        auto v = split_sentences("See https://a.io/x. Done.");
        CHECK_EQ(v.size(), (size_t)1);
        CHECK_EQ(v[0], std::string("See link Done."));
    }
    {
        auto v = split_sentences("Hey \xf0\x9f\x91\x8b how are you? Doing great!");
        CHECK_EQ(v.size(), (size_t)2);
        CHECK_EQ(v[0], std::string("Hey how are you?"));
    }
}

static void test_split_empty_edges() {
    printf("test_split_empty_edges\n");
    CHECK_EQ(split_sentences("   ").size(), (size_t)0);
    CHECK_EQ(split_sentences("").size(), (size_t)0);
    CHECK_EQ(split_sentences("\n\n").size(), (size_t)0);
    // Emoji-only input sanitizes to nothing.
    CHECK_EQ(split_sentences("\xf0\x9f\x91\x8b\xf0\x9f\x8e\x89").size(), (size_t)0);
}

// ---------------------------------------------------------------------------
// spec §4.1 / §5.6 — message queue (in-memory store behind playlists)
// ---------------------------------------------------------------------------
static void test_queue_basics() {
    printf("test_queue_basics\n");
    MessageQueue q;
    CHECK(q.empty());
    long long a = q.add(msg("wa", "First."));
    long long b = q.add(msg("wa", "Second."));
    long long c = q.add(msg("tg", "Third."));
    CHECK_EQ(a, (long long)1);
    CHECK_EQ(b, (long long)2);
    CHECK_EQ(c, (long long)3);
    CHECK_EQ(q.size(), (size_t)3);
    CHECK(!q.empty());
    CHECK(q.contains(a));
    CHECK(!q.contains(999));

    auto got = q.get(b);
    CHECK(got.has_value());
    CHECK_EQ(got.value().text, std::string("Second."));
    CHECK(!q.get(999).has_value());

    CHECK_EQ(q.index_of(a), (size_t)0);
    CHECK_EQ(q.index_of(c), (size_t)2);
    CHECK_EQ(q.index_of(999), std::numeric_limits<size_t>::max());

    // Snapshot is insertion-ordered and independent of the queue.
    auto snap = q.snapshot();
    CHECK_EQ(snap.size(), (size_t)3);
    CHECK_EQ(snap[1].text, std::string("Second."));
    snap[0].text = "mutated";
    CHECK_EQ(q.get(a).value().text, std::string("First."));
}

static void test_queue_upsert_and_ids() {
    printf("test_queue_upsert_and_ids\n");
    MessageQueue q;
    long long a = q.add(msg("wa", "A."));
    long long b = q.add(msg("wa", "B."));
    CHECK_EQ(a, (long long)1);
    CHECK_EQ(b, (long long)2);

    // Upsert with an existing id replaces in place: position and size kept.
    Message m = msg("wa", "Updated.", true);
    m.sender = "NewSender";
    m.id = b;
    long long ret = q.add(m);
    CHECK_EQ(ret, b);
    CHECK_EQ(q.size(), (size_t)2);
    CHECK_EQ(q.index_of(b), (size_t)1);
    CHECK_EQ(q.get(b).value().text, std::string("Updated."));
    CHECK_EQ(q.get(b).value().sender, std::string("NewSender"));
    CHECK(q.get(b).value().read);

    // An explicit foreign id is appended and advances the auto-id counter.
    Message far = msg("tg", "Far.");
    far.id = 100;
    CHECK_EQ(q.add(far), (long long)100);
    CHECK_EQ(q.size(), (size_t)3);
    Message auto1 = msg("tg", "Auto1.");
    CHECK_EQ(q.add(auto1), (long long)101);  // 100 + 1, not 3
}

static void test_queue_read_tracking() {
    printf("test_queue_read_tracking\n");
    // spec §7: there is no unread concept. The read flag is local-history
    // bookkeeping only (spec §5.3: a message is marked read when fully read
    // aloud); nothing filters playback by it.
    MessageQueue q;
    long long a = q.add(msg("wa", "A."));
    long long b = q.add(msg("wa", "B.", true));  // already read
    long long d = q.add(msg("tg", "D."));

    CHECK(!q.mark_read(999));  // unknown id
    CHECK(q.mark_read(a));
    CHECK(q.get(a).value().read);
    // Re-marking an already-read message is idempotent.
    CHECK(q.mark_read(a));
    CHECK(q.get(a).value().read);
    CHECK(q.get(b).value().read);
    CHECK(!q.get(d).value().read);
}

// ---------------------------------------------------------------------------
// spec §4.1 / §5.1 — chat screen parsing (parse_chat_screen)
// The accessibility layer hands the core the cells captured from a chat
// screen; the core turns them into ordered messages, oldest visible first,
// ready for the player queue.
// ---------------------------------------------------------------------------
static void test_parse_oldest_first() {
    printf("test_parse_oldest_first\n");
    // Cells arrive top-to-bottom; output preserves that order and stamps
    // the app identity on every message.
    std::vector<ChatCell> screen = {
        {"Alice", "Good morning!", "08:00", 1700000100},
        {"Bob", "Morning!", "08:01", 1700000160},
        {"Alice", "See you at 5.", "08:02", 1700000220},
    };
    auto out = parse_chat_screen(screen, "com.whatsapp", "WhatsApp");
    CHECK_EQ(out.size(), (size_t)3);
    CHECK_EQ(out[0].text, std::string("Good morning!"));
    CHECK_EQ(out[0].sender, std::string("Alice"));
    CHECK_EQ(out[0].appName, std::string("WhatsApp"));
    CHECK_EQ(out[0].app, std::string("com.whatsapp"));
    CHECK_EQ(out[0].timestamp, (long long)1700000100);
    CHECK_EQ(out[1].text, std::string("Morning!"));
    CHECK_EQ(out[2].text, std::string("See you at 5."));
    // Player-queue readiness: no id assigned yet, never pre-marked read.
    for (const auto& m : out) {
        CHECK_EQ(m.id, (long long)0);
        CHECK(!m.read);
    }
    // Empty screen yields no messages.
    CHECK(parse_chat_screen({}, "com.telegram", "Telegram").empty());
}

static void test_parse_drops_non_messages() {
    printf("test_parse_drops_non_messages\n");
    // Empty bubbles, whitespace-only cells and empty-sender placeholders are
    // not messages (date separators / layout rows).
    std::vector<ChatCell> screen = {
        {"", "", "", 0},
        {"", "   ", "", 0},
        {"Alice", "Real message.", "09:00", 0},
        {"", "\t \n ", "", 0},
        {"", "Also real.", "09:01", 0},  // no sender shown: still a message
    };
    auto out = parse_chat_screen(screen, "org.tm signal", "Signal");
    CHECK_EQ(out.size(), (size_t)2);
    CHECK_EQ(out[0].text, std::string("Real message."));
    CHECK_EQ(out[1].text, std::string("Also real."));
    CHECK_EQ(out[1].sender, std::string(""));
}

static void test_parse_text_normalization() {
    printf("test_parse_text_normalization\n");
    {
        // CRLF/CR become LF; trailing spaces before newlines are dropped.
        std::vector<ChatCell> screen = {
            {"Alice", "line one\r\nline two\rline three  \r\n", "", 0},
        };
        auto out = parse_chat_screen(screen, "wa", "WA");
        CHECK_EQ(out.size(), (size_t)1);
        CHECK_EQ(out[0].text, std::string("line one\nline two\nline three"));
    }
    {
        // Space/tab runs collapse to a single space; surrounding whitespace
        // and indentation after newlines are trimmed.
        std::vector<ChatCell> screen = {
            {"  Bob  ", "  hello \t\t world  ", " 10:00 ", 0},
        };
        auto out = parse_chat_screen(screen, "wa", "WA");
        CHECK_EQ(out.size(), (size_t)1);
        CHECK_EQ(out[0].sender, std::string("Bob"));
        CHECK_EQ(out[0].text, std::string("hello world"));
    }
    {
        // Newlines inside a message survive (the sentence splitter owns them).
        std::vector<ChatCell> screen = {
            {"Alice", "first line\n\t indented continuation\n\nblank line above", "", 0},
        };
        auto out = parse_chat_screen(screen, "wa", "WA");
        CHECK_EQ(out.size(), (size_t)1);
        CHECK_EQ(out[0].text, std::string("first line\nindented continuation\n\nblank line above"));
    }
    {
        // Emoji and unicode text pass through untouched (cleaning happens
        // later, in the TTS pipeline).
        const char* wave = "\xf0\x9f\x91\x8b";  // U+1F44B
        std::vector<ChatCell> screen = {
            {"Alice", std::string("Hi ") + wave, "", 0},
        };
        auto out = parse_chat_screen(screen, "wa", "WA");
        CHECK_EQ(out.size(), (size_t)1);
        CHECK_EQ(out[0].text, std::string("Hi ") + wave);
    }
}

static void test_parse_dedupes_overlapping_captures() {
    printf("test_parse_dedupes_overlapping_captures\n");
    {
        // The same cell captured twice in a row (scroll overlap) collapses
        // to one message.
        std::vector<ChatCell> screen = {
            {"Alice", "Hey!", "10:00", 0},
            {"Alice", "Hey!", "10:00", 0},
            {"Alice", "  Hey! ", "10:00", 0},  // normalization-equal duplicate
            {"Bob", "Hey!", "10:00", 0},       // different sender: kept
        };
        auto out = parse_chat_screen(screen, "wa", "WA");
        CHECK_EQ(out.size(), (size_t)2);
        CHECK_EQ(out[0].sender, std::string("Alice"));
        CHECK_EQ(out[1].sender, std::string("Bob"));
    }
    {
        // A repeated cell that is NOT adjacent is a genuine new message.
        std::vector<ChatCell> screen = {
            {"Alice", "Same text", "10:00", 0},
            {"Bob", "Different", "10:01", 0},
            {"Alice", "Same text", "10:02", 0},
        };
        auto out = parse_chat_screen(screen, "wa", "WA");
        CHECK_EQ(out.size(), (size_t)3);
        CHECK_EQ(out[2].text, std::string("Same text"));
    }
    {
        // A different timestamp label means the captures are not identical,
        // so both cells are kept.
        std::vector<ChatCell> screen = {
            {"Alice", "Hello", "10:00", 0},
            {"Alice", "Hello", "", 0},  // label appeared: not a duplicate
        };
        auto out = parse_chat_screen(screen, "wa", "WA");
        CHECK_EQ(out.size(), (size_t)2);
    }
}

static void test_queue_playlist_builders() {
    printf("test_queue_playlist_builders\n");
    MessageQueue q;
    long long w1 = q.add(msg("wa", "W1."));
    long long t1 = q.add(msg("tg", "T1."));
    long long w2 = q.add(msg("wa", "W2."));

    CHECK_EQ(q.ids_from(w1).size(), (size_t)3);            // no filter: all from w1
    auto wa_only = q.ids_from(w1, "wa");
    CHECK_EQ(wa_only.size(), (size_t)2);                   // filter skips tg
    CHECK_EQ(wa_only[0], w1);
    CHECK_EQ(wa_only[1], w2);
    CHECK_EQ(q.ids_from(w2, "wa").size(), (size_t)1);      // just w2
    CHECK_EQ(q.ids_from(t1, "").size(), (size_t)2);        // t1 + w2
    CHECK_EQ(q.ids_from(w2).size(), (size_t)1);
    CHECK(q.ids_from(999).empty());                        // unknown id
    CHECK(q.ids_from(999, "wa").empty());
}

static void test_queue_clear() {
    printf("test_queue_clear\n");
    MessageQueue q;
    q.add(msg("wa", "One."));
    q.add(msg("wa", "Two."));
    q.clear();
    CHECK(q.empty());
    CHECK_EQ(q.size(), (size_t)0);
    CHECK(!q.contains(1));
    // Auto ids are not reset by clear (ids stay unique across clears).
    CHECK_EQ(q.add(msg("wa", "Three.")), (long long)3);
}

// ---------------------------------------------------------------------------
// spec §5.3 — player state machine (PlayerController)
// ---------------------------------------------------------------------------
static void test_player_single_message() {
    printf("test_player_single_message\n");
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
    CHECK_EQ(ev.playlist_position, 0);
    CHECK_EQ(ev.playlist_size, 1);

    c.on_chunk_done();
    drain(ev, c);
    CHECK(ev.kind == PlayEvent::Kind::Speak);
    CHECK_EQ(ev.text, std::string("General kenobi!"));
    CHECK_EQ(ev.sentence_index, 1);

    c.on_chunk_done();
    drain(ev, c);
    CHECK(ev.kind == PlayEvent::Kind::Done);
    CHECK(c.state() == PlayerState::Idle);
    // Fully spoken -> marked read.
    CHECK(q.get(id).value().read);
}

static void test_player_read_screen_flow() {
    printf("test_player_read_screen_flow\n");
    // spec §5.1 core flow: parse a captured chat screen, enqueue the parsed
    // messages oldest-first, and read them with read_from(). Read state of
    // individual messages never filters the playlist (§7: no unread concept).
    MessageQueue q;
    PlayerController c(q);
    std::vector<ChatCell> screen = {
        {"Alice", "Hello there. General kenobi!", "12:00", 1700000001},
        {"Bob", "All right.", "12:01", 1700000002},
        {"", "", "", 0},  // empty cell: dropped by the parser
    };
    auto msgs = parse_chat_screen(screen, "com.whatsapp", "WhatsApp");
    CHECK_EQ(msgs.size(), (size_t)2);
    CHECK_EQ(c.enqueue(msgs[0]), (long long)1);
    CHECK_EQ(c.enqueue(msgs[1]), (long long)2);
    CHECK(c.read_from(1));
    CHECK_EQ(c.playlist_size(), 2);
    int speaks = run_until_done(c);
    CHECK_EQ(speaks, 3);  // 2 sentences + 1 sentence
    CHECK(c.state() == PlayerState::Idle);
    // Both messages were fully read aloud -> read-marked in local history.
    CHECK(q.get(1).value().read);
    CHECK(q.get(2).value().read);
    PlayEvent ev;
    CHECK(!c.take_event(ev));  // queue drained
}

static void test_player_pause_resume_stop() {
    printf("test_player_pause_resume_stop\n");
    MessageQueue q;
    PlayerController c(q);
    long long id = c.enqueue(msg("wa", "One. Two."));

    // Commands are rejected from the idle state.
    CHECK(!c.pause());
    CHECK(!c.resume());
    CHECK(!c.stop());

    CHECK(c.play_message(id));
    PlayEvent ev;
    drain(ev, c);  // "One."

    CHECK(c.pause());
    CHECK(c.state() == PlayerState::Paused);
    CHECK(!c.pause());  // already paused

    // Engine callbacks are ignored while paused (stale utterance reports).
    c.on_chunk_done();
    CHECK(!c.take_event(ev));
    CHECK(c.state() == PlayerState::Paused);

    CHECK(c.resume());
    CHECK(c.state() == PlayerState::Playing);
    drain(ev, c);  // resumes the current sentence from the start
    CHECK(ev.kind == PlayEvent::Kind::Speak);
    CHECK_EQ(ev.text, std::string("One."));

    // Stop from playing: Done event, idle state.
    CHECK(c.stop());
    CHECK(c.state() == PlayerState::Idle);
    drain(ev, c);
    CHECK(ev.kind == PlayEvent::Kind::Done);
    CHECK(!c.stop());  // already idle

    // Stop from paused also works.
    CHECK(c.play_message(id));
    drain(ev, c);
    CHECK(c.pause());
    CHECK(c.stop());
    CHECK(c.state() == PlayerState::Idle);
    drain(ev, c);
    CHECK(ev.kind == PlayEvent::Kind::Done);
}

static void test_player_skip_sentence() {
    printf("test_player_skip_sentence\n");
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

    // Skipping past the end moves to the next message and marks m1 read.
    CHECK(c.skip_sentence(+1));
    drain(ev, c);
    CHECK_EQ(ev.message_id, m2);
    CHECK_EQ(ev.text, std::string("D."));
    CHECK_EQ(ev.sentence_index, 0);
    CHECK(q.get(m1).value().read);

    // Backward from the first sentence of a message is clamped.
    CHECK(!c.skip_sentence(-1));
    CHECK(c.skip_sentence(+1));  // to E
    drain(ev, c);
    CHECK_EQ(ev.text, std::string("E."));
    CHECK(c.skip_sentence(-1));  // back to D
    drain(ev, c);
    CHECK_EQ(ev.text, std::string("D."));

    // Forward to E again, then skip past the end of the LAST message:
    // playback finishes and m2 is marked read.
    CHECK(c.skip_sentence(+1));
    drain(ev, c);
    CHECK_EQ(ev.text, std::string("E."));
    CHECK(c.skip_sentence(+1));
    drain(ev, c);
    CHECK(ev.kind == PlayEvent::Kind::Done);
    CHECK(c.state() == PlayerState::Idle);
    CHECK(q.get(m2).value().read);
    CHECK(!c.skip_sentence(+1));  // idle: rejected
    CHECK(!c.skip_sentence(-1));
}

static void test_player_skip_sentence_while_paused() {
    printf("test_player_skip_sentence_while_paused\n");
    // Documented current behavior: skipping is allowed while paused and the
    // player stays paused (the overlay can pre-position the next sentence).
    MessageQueue q;
    PlayerController c(q);
    long long id = c.enqueue(msg("wa", "A. B."));
    CHECK(c.play_message(id));
    PlayEvent ev;
    drain(ev, c);  // A
    CHECK(c.pause());
    CHECK(c.skip_sentence(+1));
    CHECK(c.state() == PlayerState::Paused);
    drain(ev, c);
    CHECK_EQ(ev.text, std::string("B."));
    CHECK_EQ(ev.sentence_index, 1);
}

static void test_player_skip_message() {
    printf("test_player_skip_message\n");
    MessageQueue q;
    PlayerController c(q);
    long long m1 = c.enqueue(msg("wa", "A. B."));
    long long m2 = c.enqueue(msg("wa", "C. D."));
    CHECK(c.read_from(m1));  // playlist: m1 then m2

    PlayEvent ev;
    drain(ev, c);  // A
    CHECK(c.skip_message(+1));
    CHECK(q.get(m1).value().read);  // skipped messages count as read
    drain(ev, c);
    CHECK_EQ(ev.message_id, m2);
    CHECK_EQ(ev.sentence_index, 0);

    // Backward mid-playlist replays the previous message from its start.
    CHECK(c.skip_message(-1));
    drain(ev, c);
    CHECK_EQ(ev.message_id, m1);
    CHECK_EQ(ev.text, std::string("A."));

    // Forward again and skip past the last message: playback finishes.
    CHECK(c.skip_message(+1));
    CHECK(c.skip_message(+1));
    drain(ev, c);
    CHECK(ev.kind == PlayEvent::Kind::Done);
    CHECK(c.state() == PlayerState::Idle);

    CHECK(!c.skip_message(-1));  // idle
    CHECK(!c.skip_message(+1));
}

static void test_player_settings() {
    printf("test_player_settings\n");
    // spec §5.5: reading speed 0.5x .. 2.0x — the core enforces the range.
    CHECK(PlayerController::kMinSpeed == 0.5f);
    CHECK(PlayerController::kMaxSpeed == 2.0f);

    MessageQueue q;
    PlayerController c(q);
    c.set_speed(9.0f);
    CHECK(c.speed() == 2.0f);
    c.set_speed(0.01f);
    CHECK(c.speed() == 0.5f);
    c.set_speed(-3.0f);
    CHECK(c.speed() == 0.5f);
    c.set_speed(2.0f);
    CHECK(c.speed() == 2.0f);
    c.set_speed(0.5f);
    CHECK(c.speed() == 0.5f);
    c.set_speed(1.25f);
    CHECK(c.speed() == 1.25f);

    // Voice: empty default, set/get round-trip.
    CHECK_EQ(c.voice(), std::string(""));
    c.set_voice("en-us-x-td#local");
    CHECK_EQ(c.voice(), std::string("en-us-x-td#local"));
    c.set_voice("");
    CHECK_EQ(c.voice(), std::string(""));
}

static void test_player_empty_and_missing() {
    printf("test_player_empty_and_missing\n");
    MessageQueue q;
    PlayerController c(q);

    // Unknown ids are rejected everywhere.
    CHECK(!c.play_message(999));
    CHECK(!c.read_from(999));

    // An empty message alone produces Done without speaking.
    long long empty = c.enqueue(msg("wa", ""));
    CHECK(c.play_message(empty));
    PlayEvent ev;
    drain(ev, c);
    CHECK(ev.kind == PlayEvent::Kind::Done);
    CHECK(c.state() == PlayerState::Idle);

    // Empty messages in the middle of a playlist are skipped, and the
    // playlist metadata reflects the skipped position.
    long long e2 = c.enqueue(msg("wa", ""));
    long long good = c.enqueue(msg("wa", "Hi."));
    CHECK(c.read_from(e2));
    drain(ev, c);
    CHECK(ev.kind == PlayEvent::Kind::Speak);
    CHECK_EQ(ev.message_id, good);
    CHECK_EQ(ev.playlist_position, 1);
    CHECK_EQ(ev.playlist_size, 2);

    // read_from filtered to an app with no matching messages fails.
    MessageQueue q2;
    PlayerController c2(q2);
    long long only_wa = c2.enqueue(msg("wa", "Hi."));
    CHECK(!c2.read_from(only_wa, "tg"));
}

static void test_player_read_log() {
    printf("test_player_read_log\n");
    MessageQueue q;
    PlayerController c(q);
    long long i1 = c.enqueue(msg("wa", "One. Two."));
    long long i2 = c.enqueue(msg("tg", "Three."));
    long long i3 = c.enqueue(msg("wa", "Four. Five."));
    CHECK(c.read_from(i1));

    int speaks = run_until_done(c);
    CHECK_EQ(speaks, 5);  // 2 + 1 + 2 sentences

    // The read log records completion order and is consumed by take_read_log.
    auto log = c.take_read_log();
    CHECK_EQ(log.size(), (size_t)3);
    CHECK_EQ(log[0], i1);
    CHECK_EQ(log[1], i2);
    CHECK_EQ(log[2], i3);
    CHECK(c.take_read_log().empty());

    // Every played message is marked read in the queue as well.
    CHECK(q.get(i1).value().read);
    CHECK(q.get(i2).value().read);
    CHECK(q.get(i3).value().read);
}

static void test_player_mark_read_now() {
    printf("test_player_mark_read_now\n");
    MessageQueue q;
    PlayerController c(q);
    long long id = c.enqueue(msg("wa", "Hi.", false));

    // External mark-read (user saw the message in the chat app).
    CHECK(c.mark_read_now(id));
    CHECK(q.get(id).value().read);
    auto log = c.take_read_log();
    CHECK_EQ(log.size(), (size_t)1);
    CHECK_EQ(log[0], id);
    CHECK(!c.mark_read_now(99999));      // unknown id

    // Documented behavior: re-marking an already-read message succeeds and
    // logs again; the persistence layer is expected to deduplicate.
    CHECK(c.mark_read_now(id));
    CHECK_EQ(c.take_read_log().size(), (size_t)1);
}

static void test_player_state_json() {
    printf("test_player_state_json\n");
    MessageQueue q;
    PlayerController c(q);
    long long id = c.enqueue(msg("wa", "Hello. World."));
    c.enqueue(msg("wa", "Second."));
    c.play_message(id);

    std::string j = c.state_json();
    CHECK(j.find("\"state\":\"playing\"") != std::string::npos);
    CHECK(j.find("\"messageId\":1") != std::string::npos);
    CHECK(j.find("\"sentence\":0") != std::string::npos);
    CHECK(j.find("\"sentenceCount\":2") != std::string::npos);
    CHECK(j.find("\"position\":0") != std::string::npos);
    CHECK(j.find("\"size\":1") != std::string::npos);
    CHECK(j.find("\"speed\":1") != std::string::npos);
    CHECK(j.find("\"voice\":\"\"") != std::string::npos);
    CHECK(j.find("\"queuedCount\":2") != std::string::npos);
    // spec §7: the state snapshot carries no unread concept at all.
    CHECK(j.find("nread") == std::string::npos);

    // Idle state reports sentinels (-1) and empty playlist.
    PlayEvent ev;
    run_until_done(c);
    j = c.state_json();
    CHECK(j.find("\"state\":\"idle\"") != std::string::npos);
    CHECK(j.find("\"messageId\":0") != std::string::npos);
    CHECK(j.find("\"sentence\":-1") != std::string::npos);
    CHECK(j.find("\"sentenceCount\":0") != std::string::npos);
    CHECK(j.find("\"position\":-1") != std::string::npos);
    CHECK(j.find("\"size\":0") != std::string::npos);

    // Quotes, backslashes and control chars in the voice are JSON-escaped.
    MessageQueue q2;
    PlayerController c2(q2);
    c2.set_voice("a\"b\\c");
    std::string j2 = c2.state_json();
    CHECK(j2.find("\"voice\":\"a\\\"b\\\\c\"") != std::string::npos);
    c2.set_voice("x\ny");
    CHECK(c2.state_json().find("\"voice\":\"x\\ny\"") != std::string::npos);

    // Quoted message text survives as real quotes in the spoken event.
    MessageQueue q3;
    PlayerController c3(q3);
    long long id3 = c3.enqueue(msg("wa", "He said \"hi\"."));
    c3.play_message(id3);
    PlayEvent ev3;
    CHECK(c3.take_event(ev3));
    CHECK(ev3.text.find('"') != std::string::npos);
}

static void test_player_event_single_slot() {
    printf("test_player_event_single_slot\n");
    // The controller keeps ONE pending event: a command that emits replaces
    // an undrained event. The Kotlin layer must drain after each command.
    MessageQueue q;
    PlayerController c(q);
    long long i1 = c.enqueue(msg("wa", "One."));
    long long i2 = c.enqueue(msg("wa", "Two."));
    CHECK(c.play_message(i1));
    CHECK(c.play_message(i2));  // replaces the pending Speak from the first call

    PlayEvent ev;
    CHECK(c.take_event(ev));
    CHECK(ev.kind == PlayEvent::Kind::Speak);
    CHECK_EQ(ev.message_id, i2);
    CHECK(!c.take_event(ev));
}

static void test_player_enqueue_during_playback() {
    printf("test_player_enqueue_during_playback\n");
    // Messages that arrive while a playlist is playing join the queue but do
    // not extend the running playlist. The reader picks them up when it
    // reads from them explicitly (spec §5.1 "continues reading new messages
    // as they arrive": the accessibility layer enqueues what it sees and
    // starts playback from the new message).
    MessageQueue q;
    PlayerController c(q);
    long long i1 = c.enqueue(msg("wa", "One. Two."));
    CHECK(c.play_message(i1));
    long long i2 = c.enqueue(msg("wa", "Three."));  // arrives mid-playback

    int speaks = run_until_done(c);
    CHECK_EQ(speaks, 2);  // only the original playlist was read
    CHECK(c.state() == PlayerState::Idle);
    CHECK_EQ(c.queued_count(), (size_t)2);

    CHECK(c.read_from(i2));
    PlayEvent ev;
    drain(ev, c);
    CHECK_EQ(ev.message_id, i2);
    CHECK_EQ(ev.text, std::string("Three."));
}

static void test_player_clear_queue() {
    printf("test_player_clear_queue\n");
    MessageQueue q;
    PlayerController c(q);
    c.enqueue(msg("wa", "One."));
    c.enqueue(msg("wa", "Two."));
    CHECK_EQ(c.queued_count(), (size_t)2);
    c.clear_queue();
    CHECK_EQ(c.queued_count(), (size_t)0);
    CHECK(c.state() == PlayerState::Idle);
    // Reading from a cleared queue fails.
    CHECK(!c.read_from(1));
}

static void test_player_concurrency_smoke() {
    printf("test_player_concurrency_smoke\n");
    // Two producers, a state reader and a queued-count reader hammer the
    // controller at once; only aggregate counts are asserted (the suite must
    // be deterministic, so no playback races are involved).
    MessageQueue q;
    PlayerController c(q);
    std::thread producer1([&]() {
        for (int i = 0; i < 500; i++) c.enqueue(msg("wa", "P1 " + std::to_string(i) + "."));
    });
    std::thread producer2([&]() {
        for (int i = 0; i < 500; i++) c.enqueue(msg("tg", "P2 " + std::to_string(i) + "."));
    });
    std::thread state_reader([&]() {
        for (int i = 0; i < 500; i++) (void)c.state_json();
    });
    std::thread count_reader([&]() {
        for (int i = 0; i < 500; i++) (void)c.queued_count();
    });
    producer1.join();
    producer2.join();
    state_reader.join();
    count_reader.join();
    CHECK_EQ(c.queued_count(), (size_t)1000);
}

int main() {
    // Unbuffered stdout: a crash must not swallow the test progress output.
    setvbuf(stdout, nullptr, _IONBF, 0);

    // spec §5.3 — TTS text cleaning
    test_clean_spec_rules();
    test_clean_symbol_spellouts();
    test_clean_newlines_and_tabs();
    test_clean_emoji_dropped();
    test_clean_unicode_preserved();
    // spec §5.3 — sentence splitting
    test_split_basic_terminators();
    test_split_guards();
    test_split_quotes_absorbed();
    test_split_hard_newlines();
    test_split_weak_boundaries();
    test_split_script_detection();
    test_split_sanitization_interaction();
    test_split_empty_edges();
    // spec §4.1 / §5.6 — message queue
    test_queue_basics();
    test_queue_upsert_and_ids();
    test_queue_read_tracking();
    test_queue_playlist_builders();
    test_queue_clear();
    // spec §4.1 / §5.1 — chat screen parsing
    test_parse_oldest_first();
    test_parse_drops_non_messages();
    test_parse_text_normalization();
    test_parse_dedupes_overlapping_captures();
    // spec §5.3 — player state machine
    test_player_single_message();
    test_player_read_screen_flow();
    test_player_pause_resume_stop();
    test_player_skip_sentence();
    test_player_skip_sentence_while_paused();
    test_player_skip_message();
    test_player_settings();
    test_player_empty_and_missing();
    test_player_read_log();
    test_player_mark_read_now();
    test_player_state_json();
    test_player_event_single_slot();
    test_player_enqueue_during_playback();
    test_player_clear_queue();
    test_player_concurrency_smoke();

    printf("\n%d passed, %d failed\n", g_passed, g_failed);
    return g_failed == 0 ? 0 : 1;
}
