# EchoRead native core
# The C++ core is platform-independent except jni_bridge.cpp.
cmake_minimum_required(VERSION 3.22.1)
project(echocore CXX)

add_library(echocore SHARED
        src/message_queue.cpp
        src/text_processor.cpp
        src/sentence_splitter.cpp
        src/player_controller.cpp
        src/chat_screen_parser.cpp
        jni_bridge.cpp)

target_include_directories(echocore PRIVATE include)
target_compile_features(echocore PUBLIC cxx_std_17)

find_library(log-lib log)
target_link_libraries(echocore ${log-lib})
