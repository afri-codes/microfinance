package tz.com.microfinace.DocumentManagement.services;

import org.junit.jupiter.api.Test;

import java.io.DataInputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Against a fake clamd that speaks INSTREAM. */
class VirusScannerTest {

    private int fakeClamd(String verdictWhenContains) throws Exception {
        ServerSocket server = new ServerSocket(0);
        Thread t = new Thread(() -> {
            for (int k = 0; k < 2; k++) {
                try (Socket s = server.accept()) {
                    DataInputStream in = new DataInputStream(s.getInputStream());
                    in.readNBytes("zINSTREAM\0".length());
                    StringBuilder body = new StringBuilder();
                    for (int n = in.readInt(); n > 0; n = in.readInt()) body.append(new String(in.readNBytes(n), StandardCharsets.US_ASCII));
                    String answer = body.toString().contains(verdictWhenContains) ? "stream: Eicar-Test-Signature FOUND\0" : "stream: OK\0";
                    s.getOutputStream().write(answer.getBytes(StandardCharsets.US_ASCII));
                } catch (Exception ignored) {
                    return;
                }
            }
        });
        t.setDaemon(true);
        t.start();
        return server.getLocalPort();
    }

    @Test
    void anInfectedFileIsRefusedAndACleanOnePasses() throws Exception {
        int port = fakeClamd("EICAR");
        VirusScanner scanner = new VirusScanner("127.0.0.1", port, true, 5000);
        scanner.check("a clean payslip".getBytes());
        assertThatThrownBy(() -> scanner.check("X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!".getBytes()))
                .hasMessageContaining("virus");
    }

    @Test
    void anUnreachableScannerBlocksUploadsOnlyWhenRequired() {
        new VirusScanner("127.0.0.1", 1, false, 500).check("x".getBytes());
        assertThatThrownBy(() -> new VirusScanner("127.0.0.1", 1, true, 500).check("x".getBytes())).hasMessageContaining("could not be checked");
        assertThat(true).isTrue();
    }
}
