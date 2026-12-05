/**
 * MorseESP32 Web Serial Controller
 * Communicates directly with ESP32-WROOM-32 over USB (115200 baud) via Web Serial API.
 */

const connectBtn = document.getElementById("connectBtn");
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

let port = null;
let reader = null;
let writer = null;
let keepReading = false;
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
  connectBtn.disabled = connected;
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

async function sendCommand(cmd) {
  if (!writer) return;
  try {
    const data = new TextEncoder().encode(cmd + "\n");
    await writer.write(data);
    appendLog(">> " + cmd);
  } catch (err) {
    appendLog("[ERROR] Write failed: " + err.message);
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
    flashIndicatorsForLine(payload);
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
  try {
    port = await navigator.serial.requestPort();
    await port.open({ baudRate: 115200 });

    // Prevent DTR/RTS from holding ESP32 in reset
    try {
      await port.setSignals({ dataTerminalReady: false, requestToSend: false });
    } catch (_) {
      // Some virtual serial drivers ignore setSignals
    }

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

async function disconnectEsp32() {
  keepReading = false;
  try {
    if (reader) {
      await reader.cancel();
    }
  } catch (_) {}
  try {
    if (writer) {
      writer.releaseLock();
      writer = null;
    }
  } catch (_) {}
  try {
    if (port) {
      await port.close();
      port = null;
    }
  } catch (_) {}

  setConnectedUI(false, "Disconnected");
  appendLog("[WEB] Disconnected.");
}

connectBtn.addEventListener("click", connectEsp32);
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
