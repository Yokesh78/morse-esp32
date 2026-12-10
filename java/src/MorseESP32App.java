import com.fazecast.jSerialComm.SerialPort;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * MorseESP32App — Java Swing Desktop Interface for ESP32 Bidirectional Morse Translator.
 *
 * Supports:
 *  1. Hardware Mode: Connects to ESP32-WROOM-32 over USB Serial (115200 baud) via jSerialComm.
 *  2. Software Demo Mode: Runs full Morse encoding/decoding + synthesized buzzer tones in software
 *     when no physical ESP32 board is connected.
 */
public class MorseESP32App extends JFrame {

    private static final Map<Character, String> MORSE_TABLE = new HashMap<>();
    private static final Map<String, Character> REVERSE_MORSE = new HashMap<>();

    static {
        String[][] entries = {
            {"A", ".-"}, {"B", "-..."}, {"C", "-.-."}, {"D", "-.."},
            {"E", "."}, {"F", "..-."}, {"G", "--."}, {"H", "...."},
            {"I", ".."}, {"J", ".---"}, {"K", "-.-"}, {"L", ".-.."},
            {"M", "--"}, {"N", "-."}, {"O", "---"}, {"P", ".--."},
            {"Q", "--.-"}, {"R", ".-."}, {"S", "..."}, {"T", "-"},
            {"U", "..-"}, {"V", "...-"}, {"W", ".--"}, {"X", "-..-"},
            {"Y", "-.--"}, {"Z", "--.."},
            {"0", "-----"}, {"1", ".----"}, {"2", "..---"}, {"3", "...--"},
            {"4", "....-"}, {"5", "....."}, {"6", "-...."}, {"7", "--..."},
            {"8", "---.."}, {"9", "----."}
        };
        for (String[] e : entries) {
            MORSE_TABLE.put(e[0].charAt(0), e[1]);
            REVERSE_MORSE.put(e[1], e[0].charAt(0));
        }
    }

    private JComboBox<String> portCombo;
    private JButton refreshBtn;
    private JButton connectBtn;
    private JButton demoBtn;
    private JButton testBtn;
    private JButton muteBtn;
    private JLabel statusLabel;

    private JTextField textInputField;
    private JButton encodeBtn;
    private JTextField morseOutputField;
    private JButton copyToDecodeBtn;

    private JTextField morseInputField;
    private JButton decodeBtn;
    private JTextField decodedTextField;

    private JTextArea logArea;

    private SerialPort activePort;
    private OutputStream serialOut;
    private volatile boolean reading = false;
    private volatile boolean demoMode = false;
    private volatile int demoToken = 0;
    private volatile boolean muted = false;

    public MorseESP32App() {
        super("MorseESP32 — Java & ESP32 Bidirectional Morse Translator");
        initUI();
        refreshPorts();
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(820, 610);
        setLocationRelativeTo(null);
    }

    private void initUI() {
        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(new EmptyBorder(12, 12, 12, 12));
        setContentPane(root);

        // --- Top Connection Bar ---
        JPanel topBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
        topBar.setBorder(new TitledBorder("1. ESP32 Serial Connection (115200 baud)"));

        portCombo = new JComboBox<>();
        portCombo.setPreferredSize(new Dimension(115, 28));
        refreshBtn = new JButton("Refresh");
        connectBtn = new JButton("Connect");
        demoBtn = new JButton("Demo Mode (No Board)");
        testBtn = new JButton("Test Hardware");
        muteBtn = new JButton("Mute Buzzer");
        statusLabel = new JLabel("Disconnected");
        statusLabel.setForeground(new Color(180, 40, 40));
        statusLabel.setFont(statusLabel.getFont().deriveFont(Font.BOLD));

        testBtn.setEnabled(false);
        muteBtn.setEnabled(false);

        topBar.add(new JLabel("Port:"));
        topBar.add(portCombo);
        topBar.add(refreshBtn);
        topBar.add(connectBtn);
        topBar.add(demoBtn);
        topBar.add(testBtn);
        topBar.add(muteBtn);
        topBar.add(Box.createHorizontalStrut(6));
        topBar.add(statusLabel);

        root.add(topBar, BorderLayout.NORTH);

        // --- Center Panel: Encode + Decode ---
        JPanel centerPanel = new JPanel(new GridLayout(2, 1, 10, 10));

        JPanel encodePanel = new JPanel(new GridBagLayout());
        encodePanel.setBorder(new TitledBorder("2. Text -> Morse Code (Green LED = Dot, Red LED = Dash)"));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(5, 6, 5, 6);
        c.fill = GridBagConstraints.HORIZONTAL;

        textInputField = new JTextField("HELLO JAVA");
        textInputField.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        encodeBtn = new JButton("Send & Transmit");
        encodeBtn.setEnabled(false);

        morseOutputField = new JTextField();
        morseOutputField.setEditable(false);
        morseOutputField.setFont(new Font(Font.MONOSPACED, Font.BOLD, 14));
        copyToDecodeBtn = new JButton("Copy to Decoder");

        c.gridx = 0; c.gridy = 0; c.weightx = 0;
        encodePanel.add(new JLabel("Plain Text:"), c);
        c.gridx = 1; c.weightx = 1.0;
        encodePanel.add(textInputField, c);
        c.gridx = 2; c.weightx = 0;
        encodePanel.add(encodeBtn, c);

        c.gridx = 0; c.gridy = 1; c.weightx = 0;
        encodePanel.add(new JLabel("ESP32 Morse:"), c);
        c.gridx = 1; c.weightx = 1.0;
        encodePanel.add(morseOutputField, c);
        c.gridx = 2; c.weightx = 0;
        encodePanel.add(copyToDecodeBtn, c);

        centerPanel.add(encodePanel);

        JPanel decodePanel = new JPanel(new GridBagLayout());
        decodePanel.setBorder(new TitledBorder("3. Morse Code -> Human-Readable Text (Decoded by ESP32)"));

        morseInputField = new JTextField(".... . .-.. .-.. --- / .-- --- .-. .-.. -..");
        morseInputField.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
        decodeBtn = new JButton("Decode on ESP32");
        decodeBtn.setEnabled(false);

        decodedTextField = new JTextField();
        decodedTextField.setEditable(false);
        decodedTextField.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 15));
        decodedTextField.setForeground(new Color(20, 110, 40));

        JPanel tapBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        JButton dotBtn = new JButton("Dot (.)");
        JButton dashBtn = new JButton("Dash (-)");
        JButton letterSpaceBtn = new JButton("Letter Space");
        JButton wordSpaceBtn = new JButton("Word ( / )");
        JButton clearMorseBtn = new JButton("Clear");
        tapBar.add(dotBtn);
        tapBar.add(dashBtn);
        tapBar.add(letterSpaceBtn);
        tapBar.add(wordSpaceBtn);
        tapBar.add(clearMorseBtn);

        c.gridx = 0; c.gridy = 0; c.weightx = 0;
        decodePanel.add(new JLabel("Morse Input:"), c);
        c.gridx = 1; c.weightx = 1.0;
        decodePanel.add(morseInputField, c);
        c.gridx = 2; c.weightx = 0;
        decodePanel.add(decodeBtn, c);

        c.gridx = 1; c.gridy = 1; c.gridwidth = 2; c.weightx = 1.0;
        decodePanel.add(tapBar, c);
        c.gridwidth = 1;

        c.gridx = 0; c.gridy = 2; c.weightx = 0;
        decodePanel.add(new JLabel("Decoded Text:"), c);
        c.gridx = 1; c.gridwidth = 2; c.weightx = 1.0;
        decodePanel.add(decodedTextField, c);
        c.gridwidth = 1;

        centerPanel.add(decodePanel);
        root.add(centerPanel, BorderLayout.CENTER);

        // --- Bottom: Live ESP32 Log ---
        logArea = new JTextArea(9, 60);
        logArea.setEditable(false);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JScrollPane scrollPane = new JScrollPane(logArea);
        scrollPane.setBorder(new TitledBorder("4. Live ESP32 Serial Monitor"));
        root.add(scrollPane, BorderLayout.SOUTH);

        // --- Event Listeners ---
        refreshBtn.addActionListener(e -> refreshPorts());
        connectBtn.addActionListener(e -> toggleConnection());
        demoBtn.addActionListener(e -> startDemoMode());
        testBtn.addActionListener(e -> sendCommand("TEST"));
        muteBtn.addActionListener(e -> {
            muted = !muted;
            sendCommand(muted ? "MUTE" : "UNMUTE");
            muteBtn.setText(muted ? "Unmute Buzzer" : "Mute Buzzer");
        });

        encodeBtn.addActionListener(e -> {
            String txt = textInputField.getText().trim();
            if (!txt.isEmpty()) {
                morseOutputField.setText("");
                sendCommand("ENCODE " + txt);
            }
        });

        copyToDecodeBtn.addActionListener(e -> {
            String m = morseOutputField.getText().trim();
            if (!m.isEmpty()) {
                morseInputField.setText(m);
            }
        });

        decodeBtn.addActionListener(e -> {
            String m = morseInputField.getText().trim();
            if (!m.isEmpty()) {
                decodedTextField.setText("");
                sendCommand("DECODE " + m);
            }
        });

        dotBtn.addActionListener(e -> morseInputField.setText(morseInputField.getText() + "."));
        dashBtn.addActionListener(e -> morseInputField.setText(morseInputField.getText() + "-"));
        letterSpaceBtn.addActionListener(e -> morseInputField.setText(morseInputField.getText() + " "));
        wordSpaceBtn.addActionListener(e -> morseInputField.setText(morseInputField.getText() + " / "));
        clearMorseBtn.addActionListener(e -> {
            morseInputField.setText("");
            decodedTextField.setText("");
        });
    }

    private void refreshPorts() {
        portCombo.removeAllItems();
        SerialPort[] ports = SerialPort.getCommPorts();
        String preferred = null;
        for (SerialPort p : ports) {
            String name = p.getSystemPortName();
            portCombo.addItem(name);
            if ("COM7".equalsIgnoreCase(name)) {
                preferred = name;
            }
        }
        if (preferred != null) {
            portCombo.setSelectedItem(preferred);
        }
    }

    private void toggleConnection() {
        if (demoMode || (activePort != null && activePort.isOpen())) {
            disconnect();
        } else {
            connect();
        }
    }

    private void startDemoMode() {
        demoMode = true;
        demoToken++;
        setConnectedUI(true, "Demo Mode (Software)");
        appendLog("[SIM] Software ESP32 Simulator started (no physical board required).");
        handleEsp32Line("READY:ESP32_MORSE_BRIDGE");
        sendCommand("PING");
    }

    private void connect() {
        String portName = (String) portCombo.getSelectedItem();
        if (portName == null || portName.isEmpty()) {
            appendLog("[GUI] No COM port selected. Use 'Demo Mode (No Board)' to run in software.");
            return;
        }

        SerialPort sp = SerialPort.getCommPort(portName);
        sp.setBaudRate(115200);
        sp.setNumDataBits(8);
        sp.setNumStopBits(SerialPort.ONE_STOP_BIT);
        sp.setParity(SerialPort.NO_PARITY);
        sp.setComPortTimeouts(SerialPort.TIMEOUT_READ_SEMI_BLOCKING, 200, 0);

        if (!sp.openPort()) {
            appendLog("[ERROR] Failed to open " + portName + " (use Demo Mode if board is not connected).");
            return;
        }

        sp.clearDTR();
        sp.clearRTS();

        demoMode = false;
        activePort = sp;
        serialOut = sp.getOutputStream();
        reading = true;

        Thread readerThread = new Thread(this::readLoop, "ESP32-Serial-Reader");
        readerThread.setDaemon(true);
        readerThread.start();

        setConnectedUI(true, "Connected (" + portName + ")");
        appendLog("[GUI] Connected to " + portName + " at 115200 baud.");
        sendCommand("PING");
    }

    private void disconnect() {
        demoMode = false;
        demoToken++;
        reading = false;
        if (activePort != null) {
            activePort.closePort();
            activePort = null;
        }
        serialOut = null;
        setConnectedUI(false, null);
        appendLog("[GUI] Disconnected.");
    }

    private void setConnectedUI(boolean connected, String label) {
        connectBtn.setText(connected ? "Disconnect" : "Connect");
        portCombo.setEnabled(!connected);
        refreshBtn.setEnabled(!connected);
        demoBtn.setEnabled(!connected);
        testBtn.setEnabled(connected);
        muteBtn.setEnabled(connected);
        encodeBtn.setEnabled(connected);
        decodeBtn.setEnabled(connected);
        statusLabel.setText(connected ? label : "Disconnected");
        statusLabel.setForeground(connected ? new Color(20, 130, 50) : new Color(180, 40, 40));
    }

    private void sendCommand(String cmd) {
        if (demoMode) {
            appendLog(">> " + cmd);
            runDemoCommand(cmd);
            return;
        }
        if (serialOut == null) return;
        try {
            byte[] bytes = (cmd + "\n").getBytes(StandardCharsets.UTF_8);
            serialOut.write(bytes);
            serialOut.flush();
            appendLog(">> " + cmd);
        } catch (Exception ex) {
            appendLog("[ERROR] Send failed: " + ex.getMessage());
        }
    }

    private void runDemoCommand(String cmd) {
        final int token = ++demoToken;
        Thread worker = new Thread(() -> {
            try {
                if ("PING".equalsIgnoreCase(cmd)) {
                    SwingUtilities.invokeLater(() -> handleEsp32Line("PONG:ESP32_MORSE_READY"));
                } else if ("MUTE".equalsIgnoreCase(cmd)) {
                    SwingUtilities.invokeLater(() -> handleEsp32Line("STATUS:MUTED"));
                } else if ("UNMUTE".equalsIgnoreCase(cmd)) {
                    SwingUtilities.invokeLater(() -> handleEsp32Line("STATUS:UNMUTED"));
                } else if ("TEST".equalsIgnoreCase(cmd)) {
                    for (int i = 0; i < 2 && demoMode && token == demoToken; i++) {
                        playTone(2400, 120);
                        Thread.sleep(120);
                    }
                    if (demoMode && token == demoToken) {
                        SwingUtilities.invokeLater(() -> handleEsp32Line("STATUS:TEST_OK"));
                    }
                } else if (cmd.toUpperCase().startsWith("ENCODE ")) {
                    String text = cmd.substring(7).trim().toUpperCase();
                    StringBuilder morse = new StringBuilder();
                    for (int i = 0; i < text.length(); i++) {
                        char ch = text.charAt(i);
                        if (ch == ' ') {
                            if (morse.length() > 0 && !morse.toString().endsWith("/ ")) {
                                morse.append("/ ");
                            }
                        } else if (MORSE_TABLE.containsKey(ch)) {
                            morse.append(MORSE_TABLE.get(ch)).append(" ");
                        }
                    }
                    final String morseStr = morse.toString().trim();
                    SwingUtilities.invokeLater(() -> handleEsp32Line("MORSE:" + morseStr));

                    for (int i = 0; i < text.length() && demoMode && token == demoToken; i++) {
                        char ch = text.charAt(i);
                        if (ch == ' ') {
                            SwingUtilities.invokeLater(() -> handleEsp32Line("TX: / (SPACE)"));
                            playTone(600, 260);
                            Thread.sleep(350);
                            continue;
                        }
                        String code = MORSE_TABLE.get(ch);
                        if (code == null) continue;
                        final String txMsg = "TX:" + ch + " (" + code + ")";
                        SwingUtilities.invokeLater(() -> handleEsp32Line(txMsg));
                        for (int j = 0; j < code.length() && demoMode && token == demoToken; j++) {
                            boolean isDash = code.charAt(j) == '-';
                            playTone(isDash ? 1800 : 2600, isDash ? 320 : 130);
                            if (j + 1 < code.length()) Thread.sleep(110);
                        }
                        Thread.sleep(280);
                    }
                    if (demoMode && token == demoToken) {
                        SwingUtilities.invokeLater(() -> handleEsp32Line("DONE:TX_COMPLETE"));
                    }
                } else if (cmd.toUpperCase().startsWith("DECODE ")) {
                    String[] tokens = cmd.substring(7).trim().split("\\s+");
                    StringBuilder decoded = new StringBuilder();
                    for (String t : tokens) {
                        if ("/".equals(t)) {
                            decoded.append(" ");
                        } else {
                            decoded.append(REVERSE_MORSE.getOrDefault(t, '?'));
                        }
                    }
                    final String res = decoded.toString();
                    SwingUtilities.invokeLater(() -> handleEsp32Line("TEXT:" + res));
                }
            } catch (InterruptedException ignored) {
            }
        }, "Morse-Demo-Sim");
        worker.setDaemon(true);
        worker.start();
    }

    private void playTone(int hz, int durationMs) {
        if (muted) {
            try { Thread.sleep(durationMs); } catch (InterruptedException ignored) {}
            return;
        }
        try {
            float sampleRate = 16000f;
            int numSamples = (int) (durationMs * sampleRate / 1000);
            byte[] buf = new byte[numSamples];
            for (int i = 0; i < numSamples; i++) {
                double angle = 2.0 * Math.PI * i * hz / sampleRate;
                buf[i] = (byte) (Math.sin(angle) * 45.0);
            }
            AudioFormat af = new AudioFormat(sampleRate, 8, 1, true, false);
            try (SourceDataLine sdl = AudioSystem.getSourceDataLine(af)) {
                sdl.open(af);
                sdl.start();
                sdl.write(buf, 0, buf.length);
                sdl.drain();
            }
        } catch (Exception ignored) {
        }
    }

    private void readLoop() {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(activePort.getInputStream(), StandardCharsets.UTF_8))) {
            while (reading && activePort != null && activePort.isOpen()) {
                try {
                    String line = reader.readLine();
                    if (line == null) continue;
                    final String trimmed = line.trim();
                    if (trimmed.isEmpty()) continue;

                    SwingUtilities.invokeLater(() -> handleEsp32Line(trimmed));
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ex) {
            if (reading) {
                SwingUtilities.invokeLater(() -> {
                    appendLog("[ERROR] Serial read closed: " + ex.getMessage());
                    disconnect();
                });
            }
        }
    }

    private void handleEsp32Line(String line) {
        appendLog("<< " + line);
        if (line.startsWith("MORSE:")) {
            morseOutputField.setText(line.substring("MORSE:".length()).trim());
        } else if (line.startsWith("TEXT:")) {
            decodedTextField.setText(line.substring("TEXT:".length()).trim());
        }
    }

    private void appendLog(String msg) {
        logArea.append(msg + "\n");
        logArea.setCaretPosition(logArea.getDocument().getLength());
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
            }
            new MorseESP32App().setVisible(true);
        });
    }
}
