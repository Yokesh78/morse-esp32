/**
 * MorseESP32 Web Serial + Software Demo Controller
 * Supports both real ESP32-WROOM-32 over USB Web Serial AND full Software Demo Mode
 * (with Web Audio API 2600/1800/600 Hz buzzer synthesis) when no board is attached.
 */

const connectBtn = document.getElementById("connectBtn");
const demoBtn = document.getElementById("demoBtn");
const disconnectBtn = document.getElementById("disconnectBtn");
const testBtn = document.getElementById("testBtn");
const muteBtn = document.getElementById("muteBtn");
const statusPill = document.getElementById("statusPill");
const statusText = document.getElementById("statusText");
const browserWarning = document.getElementById("browserWarning");

const kpiState = document.getElementById("kpiState");
const kpiDecoded = document.getElementById("kpiDecoded");
const kpiCount = document.getElementById("kpiCount");
const ledGreen = document.getElementById("ledGreen");
const ledRed = document.getElementById("ledRed");

const plainInput = document.getElementById("plainInput");
const encodeBtn = document.getElementById("encodeBtn");
const morseOut = document.getElementById("morseOut");
const copyMorseBtn = document.getElementById("copyMorseBtn");
const liveChar = document.getElementById("liveChar");

const morseIn = document.getElementById("morseIn");
const decodeBtn = document.getElementById("decodeBtn");
const decodedOut = document.getElementById("decodedOut");
const clearMorseBtn = document.getElementById("clearMorseBtn");

const historyBody = document.getElementById("historyBody");
const serialLog = document.getElementById("serialLog");
const clearLogBtn = document.getElementById("clearLogBtn");

const MORSE_TABLE = {
  A: ".-", B: "-...", C: "-.-.", D: "-..", E: ".", F: "..-.", G: "--.", H: "....",
  I: "..", J: ".---", K: "-.-", L: ".-..", M: "--", N: "-.", O: "---", P: ".--.",
  Q: "--.-", R: ".-.", S: "...", T: "-", U: "..-", V: "...-", W: ".--", X: "-..-",
  Y: "-.--", Z: "--..",
  "0": "-----", "1": ".----", "2": "..---", "3": "...--", "4": "....-",
  "5": ".....", "6": "-....", "7": "--...", "8": "---..", "9": "----."
};
const REVERSE_MORSE = Object.fromEntries(Object.entries(MORSE_TABLE).map(([k, v]) => [v, k]));

let port = null;
let reader = null;
let writer = null;
let keepReading = false;
let demoMode = false;
let demoCancelToken = 0;
let audioCtx = null;
let isMuted = false;
let txCount = 0;
let lastInputForHistory = "";

if (!("serial" in navigator)) {
  browserWarning.classList.remove("hidden");
  connectBtn.disabled = true;
}

function appendLog(line) {
  if (serialLog.textContent.startsWith("Waiting for USB serial")) {
    serialLog.textContent = "";
  }
  serialLog.textContent += line + "\n";
  serialLog.scrollTop = serialLog.scrollHeight;
}

function setConnectedUI(connected, labelText) {
  connectBtn.disabled = connected || !("serial" in navigator);
  demoBtn.disabled = connected;
  disconnectBtn.disabled = !connected;
  testBtn.disabled = !connected;
  muteBtn.disabled = !connected;
  encodeBtn.disabled = !connected;
  decodeBtn.disabled = !connected;

  statusText.textContent = labelText;
  statusPill.classList.toggle("status-connected", connected);
  statusPill.classList.toggle("status-disconnected", !connected);
  if (!connected) {
    kpiState.textContent = "WAITING";
    ledGreen.classList.remove("active");
    ledRed.classList.remove("active");
  }
}

function addHistoryRow(mode, inputVal, outputVal) {
  const empty = historyBody.querySelector(".empty-row");
  if (empty) empty.remove();

  const tr = document.createElement("tr");
  const now = new Date().toLocaleTimeString();
  tr.innerHTML = `
    <td>${escapeHtml(mode)}</td>
    <td class="mono-field">${escapeHtml(inputVal)}</td>
    <td class="mono-field">${escapeHtml(outputVal)}</td>
    <td>${escapeHtml(now)}</td>
  `;
  historyBody.prepend(tr);
  while (historyBody.children.length > 15) {
    historyBody.removeChild(historyBody.lastChild);
  }
}

function escapeHtml(str) {
  return String(str)
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;");
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function playTone(freqHz, durationMs) {
  if (isMuted) return;
  try {
    if (!audioCtx) {
      audioCtx = new (window.AudioContext || window.webkitAudioContext)();
    }
    if (audioCtx.state === "suspended") {
      audioCtx.resume();
    }
    const osc = audioCtx.createOscillator();
    const gain = audioCtx.createGain();
    osc.type = "square";
    osc.frequency.value = freqHz;
    gain.gain.setValueAtTime(0.06, audioCtx.currentTime);
    osc.connect(gain);
    gain.connect(audioCtx.destination);
    osc.start();
    osc.stop(audioCtx.currentTime + durationMs / 1000);
  } catch (_) {}
}

async function sendCommand(cmd) {
  if (demoMode) {
    appendLog(">> " + cmd);
    await handleDemoCommand(cmd);
    return;
  }
  if (!writer) return;
  try {
    const data = new TextEncoder().encode(cmd + "\n");
    await writer.write(data);
    appendLog(">> " + cmd);
  } catch (err) {
    appendLog("[ERROR] Write failed: " + err.message);
  }
}

async function handleDemoCommand(cmd) {
  const token = ++demoCancelToken;

  if (cmd === "PING") {
    handleEsp32Line("PONG:ESP32_MORSE_READY");
  } else if (cmd === "MUTE") {
    handleEsp32Line("STATUS:MUTED");
  } else if (cmd === "UNMUTE") {
    handleEsp32Line("STATUS:UNMUTED");
  } else if (cmd === "TEST") {
    for (let i = 0; i < 2; i++) {
      if (token !== demoCancelToken || !demoMode) return;
      ledGreen.classList.add("active");
      ledRed.classList.add("active");
      playTone(2400, 120);
      await sleep(140);
      ledGreen.classList.remove("active");
      ledRed.classList.remove("active");
      await sleep(120);
    }
    handleEsp32Line("STATUS:TEST_OK");
  } else if (cmd.startsWith("ENCODE ")) {
    const text = cmd.slice(7).trim().toUpperCase();
    const morseTokens = [];
    for (const ch of text) {
      if (ch === " ") {
        if (morseTokens.length > 0 && morseTokens[morseTokens.length - 1] !== "/") {
          morseTokens.push("/");
        }
      } else if (MORSE_TABLE[ch]) {
        morseTokens.push(MORSE_TABLE[ch]);
      }
    }
    handleEsp32Line("MORSE:" + morseTokens.join(" "));

    for (const ch of text) {
      if (token !== demoCancelToken || !demoMode) return;
      if (ch === " ") {
        handleEsp32Line("TX: / (SPACE)");
        playTone(600, 280);
        await sleep(500);
        ledGreen.classList.remove("active");
        ledRed.classList.remove("active");
        continue;
      }
      const code = MORSE_TABLE[ch];
      if (!code) continue;
      handleEsp32Line(`TX:${ch} (${code})`);
      for (let j = 0; j < code.length; j++) {
        if (token !== demoCancelToken || !demoMode) return;
        const isDash = code[j] === "-";
        ledGreen.classList.toggle("active", !isDash);
        ledRed.classList.toggle("active", isDash);
        playTone(isDash ? 1800 : 2600, isDash ? 340 : 140);
        await sleep(isDash ? 360 : 160);
        ledGreen.classList.remove("active");
        ledRed.classList.remove("active");
        if (j + 1 < code.length) await sleep(120);
      }
      await sleep(320);
    }
    if (token === demoCancelToken && demoMode) {
      handleEsp32Line("DONE:TX_COMPLETE");
    }
  } else if (cmd.startsWith("DECODE ")) {
    const tokens = cmd.slice(7).trim().split(/\s+/);
    const decoded = tokens.map((t) => (t === "/" ? " " : (REVERSE_MORSE[t] || "?"))).join("");
    for (let i = 0; i < 2; i++) {
      if (token !== demoCancelToken || !demoMode) return;
      ledGreen.classList.add("active");
      await sleep(90);
      ledGreen.classList.remove("active");
      await sleep(90);
    }
    handleEsp32Line("TEXT:" + decoded);
  }
}

function flashIndicatorsForLine(txPayload) {
  ledGreen.classList.remove("active");
  ledRed.classList.remove("active");

  if (txPayload.includes("(SPACE)")) {
    ledGreen.classList.add("active");
    ledRed.classList.add("active");
    setTimeout(() => {
      ledGreen.classList.remove("active");
      ledRed.classList.remove("active");
    }, 320);
  } else if (txPayload.includes("-")) {
    ledRed.classList.add("active");
    if (txPayload.includes(".")) ledGreen.classList.add("active");
  } else if (txPayload.includes(".")) {
    ledGreen.classList.add("active");
  }
}

function handleEsp32Line(line) {
  appendLog("<< " + line);

  if (line.startsWith("READY:") || line.startsWith("PONG:")) {
    kpiState.textContent = "READY";
  } else if (line.startsWith("MORSE:")) {
    const morse = line.slice("MORSE:".length).trim();
    morseOut.value = morse;
    kpiState.textContent = "TRANSMITTING";
    txCount++;
    kpiCount.textContent = String(txCount);
    addHistoryRow("ENCODE", lastInputForHistory, morse);
  } else if (line.startsWith("TX:")) {
    const payload = line.slice("TX:".length).trim();
    liveChar.textContent = payload || "SPACE";
    if (!demoMode) {
      flashIndicatorsForLine(payload);
    }
  } else if (line.startsWith("DONE:")) {
    kpiState.textContent = "READY";
    liveChar.textContent = "DONE";
    ledGreen.classList.remove("active");
    ledRed.classList.remove("active");
  } else if (line.startsWith("TEXT:")) {
    const decoded = line.slice("TEXT:".length).trim();
    decodedOut.value = decoded;
    kpiDecoded.textContent = decoded || "--";
    kpiState.textContent = "DECODED";
    txCount++;
    kpiCount.textContent = String(txCount);
    addHistoryRow("DECODE", lastInputForHistory, decoded);
  }
}

async function readLoop() {
  const decoder = new TextDecoder();
  let buffer = "";

  while (port && port.readable && keepReading) {
    reader = port.readable.getReader();
    try {
      while (keepReading) {
        const { value, done } = await reader.read();
        if (done) break;
        if (value) {
          buffer += decoder.decode(value, { stream: true });
          const lines = buffer.split(/\r?\n/);
          buffer = lines.pop() ?? "";
          for (const raw of lines) {
            const trimmed = raw.trim();
            if (trimmed) handleEsp32Line(trimmed);
          }
        }
      }
    } catch (err) {
      if (keepReading) {
        appendLog("[ERROR] Read interrupted: " + err.message);
      }
    } finally {
      reader.releaseLock();
      reader = null;
    }
  }
}

async function connectEsp32() {
  demoMode = false;
  try {
    port = await navigator.serial.requestPort();
    await port.open({ baudRate: 115200 });

    try {
      await port.setSignals({ dataTerminalReady: false, requestToSend: false });
    } catch (_) {}

    writer = port.writable.getWriter();
    keepReading = true;
    setConnectedUI(true, "Connected (115200)");
    appendLog("[WEB] Connected to ESP32 at 115200 baud.");

    readLoop();
    setTimeout(() => sendCommand("PING"), 350);
  } catch (err) {
    port = null;
    writer = null;
    setConnectedUI(false, "Connection failed");
    appendLog("[ERROR] " + err.message);
  }
}

function startDemoMode() {
  demoMode = true;
  demoCancelToken++;
  setConnectedUI(true, "Demo Mode (Software)");
  appendLog("[SIM] Started Software ESP32 Simulator (No hardware required).");
  handleEsp32Line("READY:ESP32_MORSE_BRIDGE");
  sendCommand("PING");
}

async function disconnectEsp32() {
  if (demoMode) {
    demoMode = false;
    demoCancelToken++;
    setConnectedUI(false, "Disconnected");
    appendLog("[SIM] Demo Mode stopped.");
    return;
  }

  keepReading = false;
  try { if (reader) await reader.cancel(); } catch (_) {}
  try { if (writer) { writer.releaseLock(); writer = null; } } catch (_) {}
  try { if (port) { await port.close(); port = null; } } catch (_) {}

  setConnectedUI(false, "Disconnected");
  appendLog("[WEB] Disconnected.");
}

connectBtn.addEventListener("click", connectEsp32);
demoBtn.addEventListener("click", startDemoMode);
disconnectBtn.addEventListener("click", disconnectEsp32);
testBtn.addEventListener("click", () => sendCommand("TEST"));

muteBtn.addEventListener("click", () => {
  isMuted = !isMuted;
  muteBtn.textContent = isMuted ? "Unmute Buzzer" : "Mute Buzzer";
  sendCommand(isMuted ? "MUTE" : "UNMUTE");
});

encodeBtn.addEventListener("click", () => {
  const txt = plainInput.value.trim();
  if (!txt) return;
  lastInputForHistory = txt;
  morseOut.value = "";
  sendCommand("ENCODE " + txt);
});

copyMorseBtn.addEventListener("click", () => {
  if (morseOut.value.trim()) {
    morseIn.value = morseOut.value.trim();
  }
});

decodeBtn.addEventListener("click", () => {
  const morse = morseIn.value.trim();
  if (!morse) return;
  lastInputForHistory = morse;
  decodedOut.value = "";
  sendCommand("DECODE " + morse);
});

document.querySelectorAll("[data-append]").forEach((btn) => {
  btn.addEventListener("click", () => {
    morseIn.value += btn.getAttribute("data-append");
  });
});

clearMorseBtn.addEventListener("click", () => {
  morseIn.value = "";
  decodedOut.value = "";
});

clearLogBtn.addEventListener("click", () => {
  serialLog.textContent = "";
});
