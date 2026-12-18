#pragma once
#include <string>

namespace echoread {

// A single captured chat message.
struct Message {
    long long id = 0;          // stable id (SQLite rowid or auto-assigned)
    std::string app;           // package name, e.g. "com.whatsapp"
    std::string appName;       // human readable name, e.g. "WhatsApp"
    std::string sender;        // contact / group name
    std::string text;          // raw message body
    bool read = false;         // has been read out loud / opened
    long long timestamp = 0;   // unix seconds
};

} // namespace echoread