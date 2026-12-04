#include <Arduino.h>
#include <ctype.h>
#include <string.h>

// ============================================================================
// MorseESP32 — Bidirectional Morse Code Encoder & Decoder
// Hardware: ESP32-WROOM-32 + Red LED (G27) + Green LED (G14) + Passive Buzzer (G13)
// ============================================================================

#define PIN_LED_RED     27
#define PIN_LED_GREEN   14
#define PIN_BUZZER      13

#define SERIAL_BAUD     115200
#define BUZZER_FREQ_HZ  2400

// Morse timing (milliseconds — comfortable pace for writing down by hand)
#define DOT_MS          250
#define DASH_MS         600
#define INTRA_GAP_MS    250
#define LETTER_GAP_MS   900
#define WORD_GAP_MS     700

struct MorseEntry {
    char ch;
    const char* code;
};

static const MorseEntry MORSE_TABLE[] = {
    {'A', ".-"},   {'B', "-..."}, {'C', "-.-."}, {'D', "-.."},
    {'E', "."},    {'F', "..-."}, {'G', "--."},  {'H', "...."},
    {'I', ".."},   {'J', ".---"}, {'K', "-.-"},  {'L', ".-.."},
    {'M', "--"},   {'N', "-."},   {'O', "---"},  {'P', ".--."},
    {'Q', "--.-"}, {'R', ".-."},  {'S', "..."},  {'T', "-"},
    {'U', "..-"},  {'V', "...-"}, {'W', ".--"},  {'X', "-..-"},
    {'Y', "-.--"}, {'Z', "--.."},
    {'0', "-----"}, {'1', ".----"}, {'2', "..---"}, {'3', "...--"},
    {'4', "....-"}, {'5', "....."}, {'6', "-...."}, {'7', "--..."},
    {'8', "---.."}, {'9', "----."}
};
static const size_t MORSE_TABLE_LEN = sizeof(MORSE_TABLE) / sizeof(MORSE_TABLE[0]);

static bool g_muted = false;
static char g_rxBuf[256];
static size_t g_rxLen = 0;

static const char* charToMorse(char c) {
    char uc = static_cast<char>(toupper(static_cast<unsigned char>(c)));
    for (size_t i = 0; i < MORSE_TABLE_LEN; ++i) {
        if (MORSE_TABLE[i].ch == uc) {
            return MORSE_TABLE[i].code;
        }
    }
    return nullptr;
}

static char morseToChar(const char* token) {
    if (strcmp(token, "/") == 0) {
        return ' ';
    }
    for (size_t i = 0; i < MORSE_TABLE_LEN; ++i) {
        if (strcmp(MORSE_TABLE[i].code, token) == 0) {
            return MORSE_TABLE[i].ch;
        }
    }
    return '?';
}

static void playSignal(bool isDash) {
    uint8_t ledPin = isDash ? PIN_LED_RED : PIN_LED_GREEN;
    uint16_t durationMs = isDash ? DASH_MS : DOT_MS;

    digitalWrite(ledPin, HIGH);
    if (!g_muted) {
        tone(PIN_BUZZER, isDash ? 1800 : 2600);
    }
    delay(durationMs);
    digitalWrite(ledPin, LOW);
    noTone(PIN_BUZZER);
}

static void handleEncode(const char* text) {
    // Build full Morse string first and send to Java
    String morseOut = "";
    size_t len = strlen(text);
    for (size_t i = 0; i < len; ++i) {
        if (text[i] == ' ') {
            if (morseOut.length() > 0 && !morseOut.endsWith("/ ")) {
                morseOut += "/ ";
            }
        } else {
            const char* code = charToMorse(text[i]);
            if (code != nullptr) {
                morseOut += code;
                morseOut += " ";
            }
        }
    }
    morseOut.trim();
    Serial.print("MORSE:");
    Serial.println(morseOut);

    // Transmit: Green LED = Dot (.), Red LED = Dash (-)
    digitalWrite(PIN_LED_GREEN, LOW);
    digitalWrite(PIN_LED_RED, LOW);
    for (size_t i = 0; i < len; ++i) {
        char c = text[i];
        if (c == ' ') {
            Serial.println("TX: / (SPACE)");
            // Distinct word-space cue: both LEDs + low 600 Hz tone
            digitalWrite(PIN_LED_GREEN, HIGH);
            digitalWrite(PIN_LED_RED, HIGH);
            if (!g_muted) tone(PIN_BUZZER, 600);
            delay(300);
            digitalWrite(PIN_LED_GREEN, LOW);
            digitalWrite(PIN_LED_RED, LOW);
            noTone(PIN_BUZZER);
            delay(WORD_GAP_MS);
            continue;
        }
        const char* code = charToMorse(c);
        if (code == nullptr) {
            continue;
        }
        Serial.printf("TX:%c (%s)\n", static_cast<char>(toupper(static_cast<unsigned char>(c))), code);
        for (size_t j = 0; code[j] != '\0'; ++j) {
            playSignal(code[j] == '-');
            if (code[j + 1] != '\0') {
                delay(INTRA_GAP_MS);
            }
        }
        delay(LETTER_GAP_MS);
    }
    Serial.println("DONE:TX_COMPLETE");
}

static void handleDecode(const char* morseStr) {
    char buf[256];
    strncpy(buf, morseStr, sizeof(buf) - 1);
    buf[sizeof(buf) - 1] = '\0';

    String decoded = "";
    char* token = strtok(buf, " \t");
    while (token != nullptr) {
        decoded += morseToChar(token);
        token = strtok(nullptr, " \t");
    }

    // Confirm decode with 2 quick Green LED blinks
    for (int i = 0; i < 2; ++i) {
        digitalWrite(PIN_LED_GREEN, LOW);
        delay(80);
        digitalWrite(PIN_LED_GREEN, HIGH);
        delay(80);
    }

    Serial.print("TEXT:");
    Serial.println(decoded);
}

static void handleLine(char* line) {
    while (*line == ' ' || *line == '\t') line++;
    size_t len = strlen(line);
    while (len > 0 && (line[len - 1] == ' ' || line[len - 1] == '\t')) {
        line[--len] = '\0';
    }
    if (len == 0) return;

    if (strcasecmp(line, "PING") == 0) {
        Serial.println("PONG:ESP32_MORSE_READY");
    } else if (strcasecmp(line, "MUTE") == 0) {
        g_muted = true;
        noTone(PIN_BUZZER);
        Serial.println("STATUS:MUTED");
    } else if (strcasecmp(line, "UNMUTE") == 0) {
        g_muted = false;
        Serial.println("STATUS:UNMUTED");
    } else if (strcasecmp(line, "TEST") == 0) {
        for (int i = 0; i < 2; ++i) {
            digitalWrite(PIN_LED_RED, HIGH);
            digitalWrite(PIN_LED_GREEN, LOW);
            if (!g_muted) tone(PIN_BUZZER, BUZZER_FREQ_HZ);
            delay(120);
            digitalWrite(PIN_LED_RED, LOW);
            digitalWrite(PIN_LED_GREEN, HIGH);
            noTone(PIN_BUZZER);
            delay(120);
        }
        Serial.println("STATUS:TEST_OK");
    } else if (strncasecmp(line, "ENCODE ", 7) == 0) {
        handleEncode(line + 7);
    } else if (strncasecmp(line, "DECODE ", 7) == 0) {
        handleDecode(line + 7);
    } else {
        Serial.print("ERROR:UNKNOWN_CMD:");
        Serial.println(line);
    }
}

void setup() {
    Serial.begin(SERIAL_BAUD);
    pinMode(PIN_LED_RED, OUTPUT);
    pinMode(PIN_LED_GREEN, OUTPUT);
    pinMode(PIN_BUZZER, OUTPUT);

    digitalWrite(PIN_LED_RED, LOW);
    digitalWrite(PIN_LED_GREEN, LOW);
    noTone(PIN_BUZZER);

    delay(250);
    Serial.println("READY:ESP32_MORSE_BRIDGE");
}

void loop() {
    while (Serial.available() > 0) {
        char c = static_cast<char>(Serial.read());
        if (c == '\r' || c == '\n') {
            if (g_rxLen > 0) {
                g_rxBuf[g_rxLen] = '\0';
                handleLine(g_rxBuf);
                g_rxLen = 0;
            }
        } else if (g_rxLen < sizeof(g_rxBuf) - 1) {
            g_rxBuf[g_rxLen++] = c;
        }
    }
    delay(5);
}
