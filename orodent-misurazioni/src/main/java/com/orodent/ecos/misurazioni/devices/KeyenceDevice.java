package com.orodent.ecos.misurazioni.devices;

import com.orodent.ecos.misurazioni.config.MeasurementSettings;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Marzia T1/CR acquisition: use the latest unread numeric frame, including pre-click data. */
final class KeyenceDevice implements MeasurementDevice {
    private final Socket socket = new Socket();
    private final Object readings = new Object();
    private final BufferedWriter writer;
    private final int timeoutMs;
    private long sequence, consumed;
    private String latest, lastInvalidResponse;
    private IOException failure;

    KeyenceDevice(MeasurementSettings.Endpoint endpoint, int timeoutMs) throws IOException {
        this.timeoutMs = timeoutMs;
        try {
            socket.connect(new InetSocketAddress(endpoint.host(), endpoint.port()), timeoutMs);
            writer =
                    new BufferedWriter(
                            new OutputStreamWriter(
                                    socket.getOutputStream(), StandardCharsets.US_ASCII));
            var reader =
                    new BufferedReader(
                            new InputStreamReader(
                                    socket.getInputStream(), StandardCharsets.US_ASCII));
            Thread.ofVirtual().name("misurazioni-keyence-reader").start(() -> receive(reader));
        } catch (IOException e) {
            close();
            throw e;
        }
    }

    private void receive(BufferedReader reader) {
        try {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) continue;
                synchronized (readings) {
                    if (numericRow(line)) {
                        latest = line;
                        sequence++;
                        lastInvalidResponse = null;
                    } else {
                        // Command errors/acknowledgements must not erase a usable measurement.
                        lastInvalidResponse = line.strip();
                    }
                    readings.notifyAll();
                }
            }
            throw new EOFException("Micrometro disconnesso.");
        } catch (IOException e) {
            synchronized (readings) {
                if (failure == null) failure = e;
                readings.notifyAll();
            }
        }
    }

    @Override
    public synchronized String measure() throws IOException, InterruptedException {
        synchronized (readings) {
            if (failure != null) throw failure;
            writer.write("T1\r");
            writer.flush();
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
            while (sequence == consumed && failure == null) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    if (lastInvalidResponse != null)
                        throw new IOException(
                                "Nessuna nuova misura numerica disponibile. Ultima risposta del"
                                        + " Keyence: "
                                        + lastInvalidResponse);
                    throw new SocketTimeoutException(
                            "Il micrometro non ha inviato una nuova misura numerica.");
                }
                TimeUnit.NANOSECONDS.timedWait(readings, remaining);
            }
            if (failure != null) throw failure;
            consumed = sequence;
            return latest.strip().replace(",", "\t").replace(".", ",");
        }
    }

    private static boolean numericRow(String line) {
        for (String column : line.strip().split("[,\\t]", -1))
            if (!column.strip().matches("[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?"))
                return false;
        return true;
    }

    @Override
    public void close() {
        synchronized (readings) {
            if (failure == null) failure = new EOFException("Micrometro disconnesso.");
            readings.notifyAll();
        }
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
