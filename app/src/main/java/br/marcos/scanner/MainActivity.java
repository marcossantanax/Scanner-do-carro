package br.marcos.scanner;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.widget.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Scanner OBD2 próprio: Bluetooth clássico (SPP) para ELM327, ex. adaptador "OBDII". */
public class MainActivity extends Activity {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final AtomicBoolean live = new AtomicBoolean(false);
    private BluetoothSocket socket; private InputStream in; private OutputStream out;
    private TextView status, panel, log; private EditText cmd;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1);

        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 40, 32, 32); root.setBackgroundColor(Color.rgb(16, 20, 24));
        TextView title = text("Scanner do Carro", 26, Color.WHITE); root.addView(title);
        status = text("Desconectado. Pareie o adaptador OBDII nas configurações Bluetooth e toque em Conectar.", 15, Color.LTGRAY);
        root.addView(status);

        LinearLayout row1 = row();
        row1.addView(button("Conectar", v -> pickDevice()));
        row1.addView(button("Dados ao vivo", v -> toggleLive()));
        root.addView(row1);
        LinearLayout row2 = row();
        row2.addView(button("Ler falhas", v -> readDtcs()));
        row2.addView(button("Apagar falhas", v -> confirmClear()));
        root.addView(row2);

        panel = text("Rotação, velocidade, temperatura e sensores aparecem aqui.", 17, Color.rgb(140, 230, 170));
        panel.setPadding(0, 24, 0, 24); root.addView(panel);

        LinearLayout row3 = row();
        cmd = new EditText(this); cmd.setHint("Comando ELM, ex.: 010C"); cmd.setTextColor(Color.WHITE);
        cmd.setHintTextColor(Color.GRAY);
        row3.addView(cmd, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        row3.addView(button("Enviar", v -> { String c = cmd.getText().toString().trim(); if (!c.isEmpty()) io.execute(() -> log(c + " → " + send(c))); }));
        root.addView(row3);

        ScrollView scroll = new ScrollView(this);
        log = text("", 13, Color.LTGRAY); scroll.addView(log);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(color); return t;
    }
    private LinearLayout row() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.HORIZONTAL); return l; }
    private Button button(String s, android.view.View.OnClickListener l) {
        Button btn = new Button(this); btn.setText(s); btn.setOnClickListener(l);
        btn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1)); return btn;
    }
    private void setStatus(String s) { ui.post(() -> status.setText(s)); }
    private void log(String s) { ui.post(() -> log.setText(s + "\n" + log.getText())); }

    private void pickDevice() {
        BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
        if (ad == null) { setStatus("Este aparelho não tem Bluetooth."); return; }
        try {
            List<BluetoothDevice> devs = new ArrayList<>(ad.getBondedDevices());
            if (devs.isEmpty()) { setStatus("Nenhum adaptador pareado. Pareie o OBDII primeiro (PIN costuma ser 1234 ou 0000)."); return; }
            String[] names = new String[devs.size()];
            for (int i = 0; i < devs.size(); i++) names[i] = devs.get(i).getName() + "  " + devs.get(i).getAddress();
            new AlertDialog.Builder(this).setTitle("Escolha o adaptador")
                .setItems(names, (d, i) -> connect(devs.get(i))).show();
        } catch (SecurityException e) { setStatus("Permissão Bluetooth negada. Libere nas configurações do app."); }
    }

    private void connect(BluetoothDevice dev) {
        setStatus("Conectando em " + dev.getName() + "…");
        io.execute(() -> {
            try {
                closeQuietly();
                socket = dev.createRfcommSocketToServiceRecord(SPP);
                socket.connect(); in = socket.getInputStream(); out = socket.getOutputStream();
                for (String c : new String[]{"ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0"})
                    log(c + " → " + send(c));
                String vin = send("0902");
                setStatus("Conectado em " + dev.getName() + ". Protocolo automático (ATSP0).");
                log("VIN (0902) → " + vin);
            } catch (Exception e) { setStatus("Falhou: " + e.getMessage() + ". Ignição ligada e adaptador encaixado?"); }
        });
    }

    /** Envia um comando e lê até o prompt '>' do ELM327. */
    private synchronized String send(String command) {
        if (out == null) return "(desconectado)";
        try {
            out.write((command + "\r").getBytes()); out.flush();
            StringBuilder sb = new StringBuilder(); long end = System.currentTimeMillis() + 8000;
            while (System.currentTimeMillis() < end) {
                if (in.available() > 0) {
                    int ch = in.read(); if (ch == '>') break; sb.append((char) ch);
                } else Thread.sleep(20);
            }
            return sb.toString().replaceAll("[\\r\\n]+", " ").trim();
        } catch (Exception e) { return "erro: " + e.getMessage(); }
    }

    private void toggleLive() {
        if (live.getAndSet(!live.get())) { setStatus("Dados ao vivo parados."); return; }
        io.execute(() -> {
            while (live.get()) {
                String rpm = pid("010C", 2), spd = pid("010D", 1), ect = pid("0105", 1),
                       iat = pid("010F", 1), load = pid("0104", 1), thr = pid("0111", 1),
                       maf = pid("0110", 2), volt = send("ATRV");
                ui.post(() -> panel.setText(
                    "Rotação: " + rpm + " rpm\nVelocidade: " + spd + " km/h\n" +
                    "Temp. motor: " + ect + " °C   Ar admissão: " + iat + " °C\n" +
                    "Carga: " + load + " %   Acelerador: " + thr + " %\n" +
                    "MAF: " + maf + " g/s   Bateria: " + volt));
                try { Thread.sleep(700); } catch (InterruptedException ignored) {}
            }
        });
    }

    /** Lê um PID do modo 01 e converte; devolve "—" se a ECU não responder. */
    private String pid(String code, int bytes) {
        String r = send(code).replaceAll("\\s", "").toUpperCase(Locale.US);
        String head = "41" + code.substring(2);
        int i = r.indexOf(head); if (i < 0) return "—";
        try {
            int a = Integer.parseInt(r.substring(i + 4, i + 6), 16);
            int bb = bytes > 1 ? Integer.parseInt(r.substring(i + 6, i + 8), 16) : 0;
            switch (code) {
                case "010C": return String.valueOf((a * 256 + bb) / 4);
                case "010D": return String.valueOf(a);
                case "0105": case "010F": return String.valueOf(a - 40);
                case "0104": case "0111": return String.valueOf(Math.round(a * 100f / 255f));
                case "0110": return String.format(Locale.US, "%.1f", (a * 256 + bb) / 100.0);
                default: return String.valueOf(a);
            }
        } catch (Exception e) { return "—"; }
    }

    private void readDtcs() {
        io.execute(() -> {
            for (String mode : new String[]{"03", "07", "0A"}) {
                String r = send(mode);
                log("Modo " + mode + " (" + (mode.equals("03") ? "guardadas" : mode.equals("07") ? "pendentes" : "permanentes") + ") → " + r);
                log(decodeDtcs(r));
            }
            log("Atenção: OBD padrão lê motor/emissões. ABS/airbag podem exigir scanner do fabricante.");
        });
    }

    private String decodeDtcs(String raw) {
        String hex = raw.replaceAll("[^0-9A-Fa-f]", "").toUpperCase(Locale.US);
        // Remove cabeçalho 43/47/4A e contagem quando presentes.
        if (hex.length() >= 4 && (hex.startsWith("43") || hex.startsWith("47") || hex.startsWith("4A"))) hex = hex.substring(4);
        StringBuilder sb = new StringBuilder("Códigos: ");
        boolean any = false;
        for (int i = 0; i + 4 <= hex.length(); i += 4) {
            String code = hex.substring(i, i + 4);
            if (code.equals("0000")) continue;
            int first = Character.digit(code.charAt(0), 16);
            sb.append("PCBU".charAt(first >> 2)).append(first & 3).append(code.substring(1)).append("  ");
            any = true;
        }
        return any ? sb.toString() : "Códigos: nenhum neste modo.";
    }

    private void confirmClear() {
        new AlertDialog.Builder(this).setTitle("Apagar falhas?")
            .setMessage("Apaga códigos e dados congelados e zera os monitores de prontidão. Só com o carro parado. Continuar?")
            .setPositiveButton("Apagar", (d, i) -> io.execute(() -> log("04 → " + send("04"))))
            .setNegativeButton("Cancelar", null).show();
    }

    private void closeQuietly() {
        try { if (socket != null) socket.close(); } catch (Exception ignored) {}
        socket = null; in = null; out = null;
    }
    @Override protected void onDestroy() { live.set(false); closeQuietly(); super.onDestroy(); }
}
