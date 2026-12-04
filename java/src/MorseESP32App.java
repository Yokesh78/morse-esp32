import com.fazecast.jSerialComm.SerialPort;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * MorseESP32App — Java Swing Desktop Interface for ESP32 Bidirectional Morse Translator.
 *
 * Connects to the ESP32-WROOM-32 over USB Serial (115200 baud) using jSerialComm:
 *  - Text -> ESP32 Morse Encoder (blinks Red LED & beeps Passive Buzzer)
 *  - Morse -> ESP32 Decoder (converts dots/dashes back to human-readable text)
 */
public class MorseESP32App extends JFrame {

    private JComboBox<String> portCombo;
    private JButton refreshBtn;
    private JButton connectBtn;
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
    private boolean muted = false;

    public MorseESP32App() {
        super("MorseESP32 — Java & ESP32 Bidirectional Morse Translator");
        initUI();
        refreshPorts();
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(760, 600);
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
        portCombo.setPreferredSize(new Dimension(130, 28));
        refreshBtn = new JButton("Refresh");
        connectBtn = new JButton("Connect");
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
        topBar.add(testBtn);
        topBar.add(muteBtn);
        topBar.add(Box.createHorizontalStrut(8));
        topBar.add(statusLabel);

        root.add(topBar, BorderLayout.NORTH);

        // --- Center Panel: Encode + Decode ---
        JPanel centerPanel = new JPanel(new GridLayout(2, 1, 10, 10));

        // Panel A: Text -> Morse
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

        // Panel B: Morse -> Human-Readable Text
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
        if (activePort != null && activePort.isOpen()) {
            disconnect();
        } else {
            connect();
        }
    }

    private void connect() {
        String portName = (String) portCombo.getSelectedItem();
        if (portName == null || portName.isEmpty()) {
            appendLog("[GUI] No COM port selected.");
            return;
        }

        SerialPort sp = SerialPort.getCommPort(portName);
        sp.setBaudRate(115200);
        sp.setNumDataBits(8);
        sp.setNumStopBits(SerialPort.ONE_STOP_BIT);
        sp.setParity(SerialPort.NO_PARITY);
        sp.setComPortTimeouts(SerialPort.TIMEOUT_READ_SEMI_BLOCKING, 200, 0);

        if (!sp.openPort()) {
            appendLog("[ERROR] Failed to open " + portName + " (close Arduino Serial Monitor if open).");
            return;
        }

        // Prevent DTR/RTS from holding ESP32 in reset
        sp.clearDTR();
        sp.clearRTS();

        activePort = sp;
        serialOut = sp.getOutputStream();
        reading = true;

        Thread readerThread = new Thread(this::readLoop, "ESP32-Serial-Reader");
        readerThread.setDaemon(true);
        readerThread.start();

        setConnectedUI(true, portName);
        appendLog("[GUI] Connected to " + portName + " at 115200 baud.");
        sendCommand("PING");
    }

    private void disconnect() {
        reading = false;
        if (activePort != null) {
            activePort.closePort();
            activePort = null;
        }
        serialOut = null;
        setConnectedUI(false, null);
        appendLog("[GUI] Disconnected.");
    }

    private void setConnectedUI(boolean connected, String portName) {
        connectBtn.setText(connected ? "Disconnect" : "Connect");
        portCombo.setEnabled(!connected);
        refreshBtn.setEnabled(!connected);
        testBtn.setEnabled(connected);
        muteBtn.setEnabled(connected);
        encodeBtn.setEnabled(connected);
        decodeBtn.setEnabled(connected);
        statusLabel.setText(connected ? "Connected (" + portName + ")" : "Disconnected");
        statusLabel.setForeground(connected ? new Color(20, 130, 50) : new Color(180, 40, 40));
    }

    private void sendCommand(String cmd) {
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
                    // Semi-blocking read timeout; loop continues cleanly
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
