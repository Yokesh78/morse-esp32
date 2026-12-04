# Bidirectional Java-to-ESP32 Morse Code Transceiver with Audio-Visual Signaling

A Java Swing desktop application that communicates over USB Serial (`115200` baud) with an **ESP32-WROOM-32** hardware backend to encode plain text into Morse code (audio + dual-LED signaling) and decode Morse code back into human-readable text.

---

## Architecture

```text
Java Swing GUI (MorseESP32App.java)
        │
        │  USB Serial (COM7 @ 115200 baud, 8N1 via jSerialComm)
        ▼
ESP32-WROOM-32 Hardware Backend (MorseESP32.ino)
        ├── GPIO 14 -> Green LED (Dot: 250 ms @ 2600 Hz, Decode Confirm)
        ├── GPIO 27 -> Red LED   (Dash: 600 ms @ 1800 Hz)
        └── GPIO 13 -> Buzzer    (Both LEDs + 600 Hz tone for Word Space)
```

---

## Hardware Wiring (ESP32-WROOM-32)

| Component | ESP32 Pin | Notes |
|-----------|-----------|-------|
| **Green LED** | `G14` | `220 Ω` resistor → LED `+`, LED `-` → `GND` |
| **Red LED** | `G27` | `220 Ω` resistor → LED `+`, LED `-` → `GND` |
| **Passive Buzzer** | `G13` | Buzzer `+` → `G13`, Buzzer `-` → `GND` |

---

## Project Structure

- `firmware/MorseESP32/MorseESP32.ino` — ESP32 Arduino sketch (Morse encoder/decoder, serial CLI, LED/buzzer driver)
- `java/src/MorseESP32App.java` — Java Swing GUI & `jSerialComm` serial client
- `lib/jSerialComm-2.11.0.jar` — Cross-platform Java serial library
- `run_morse_app.bat` — Windows one-click launcher

---

## How to Build & Run

### 1. Upload ESP32 Firmware
Open `firmware/MorseESP32/MorseESP32.ino` in **Arduino IDE 2**, select **ESP32 Dev Module** (`Upload Speed: 115200`), and click **Upload**.

### 2. Compile & Run Java GUI
```powershell
javac -cp "lib\jSerialComm-2.11.0.jar" -d "java\out" "java\src\MorseESP32App.java"
java -cp "java\out;lib\jSerialComm-2.11.0.jar" MorseESP32App
```
Or simply double-click `run_morse_app.bat` on Windows.
