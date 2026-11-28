package tz.com.microfinace.DocumentManagement.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Virus scan of every uploaded file (BP-42 "upload documents: virus scan, file type check") with ClamAV's clamd over
 * TCP (INSTREAM). Configured by {@code files.antivirus.host}; an infected file is refused. When clamd cannot be reached
 * the upload is refused too if {@code files.antivirus.required} (production), otherwise it is accepted and logged.
 */
@Slf4j
@Component
public class VirusScanner {
    private static final int CHUNK = 64 * 1024;
    private final String host;
    private final int port;
    private final boolean required;
    private final int timeoutMs;

    public VirusScanner(@Value("${files.antivirus.host:}") String host, @Value("${files.antivirus.port:3310}") int port,
                        @Value("${files.antivirus.required:false}") boolean required, @Value("${files.antivirus.timeout-ms:15000}") int timeoutMs) {
        this.host = host;
        this.port = port;
        this.required = required;
        this.timeoutMs = timeoutMs;
    }

    public void check(byte[] data) {
        if (host == null || host.isBlank()) {
            if (required) throw new AfriException("Uploads are paused: the virus scanner is not configured", ResponseEnum.FAILED);
            return;
        }
        String answer;
        try {
            answer = scan(data);
        } catch (IOException e) {
            log.error("Virus scanner {}:{} not reached: {}", host, port, e.getMessage());
            if (required) throw new AfriException("The file could not be checked for viruses; try again shortly", ResponseEnum.FAILED);
            return;
        }
        if (answer.endsWith("FOUND")) {
            log.warn("VIRUS_FOUND in an upload ({} bytes): {}", data.length, answer);
            throw new AfriException("The file contains a virus and was refused", ResponseEnum.VALIDATION_ERROR);
        }
        if (!answer.endsWith("OK")) {
            log.error("Virus scanner answered '{}'", answer);
            if (required) throw new AfriException("The file could not be checked for viruses; try again shortly", ResponseEnum.FAILED);
        }
    }

    /** clamd INSTREAM: chunks of [4-byte length][bytes], ended by a zero length; the answer is "stream: OK" or "stream: X FOUND". */
    String scan(byte[] data) throws IOException {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), timeoutMs);
            s.setSoTimeout(timeoutMs);
            DataOutputStream out = new DataOutputStream(s.getOutputStream());
            out.write("zINSTREAM\0".getBytes(StandardCharsets.US_ASCII));
            for (int i = 0; i < data.length; i += CHUNK) {
                int n = Math.min(CHUNK, data.length - i);
                out.writeInt(n);
                out.write(data, i, n);
            }
            out.writeInt(0);
            out.flush();
            InputStream in = s.getInputStream();
            return new String(in.readAllBytes(), StandardCharsets.US_ASCII).replace("\0", "").trim();
        }
    }
}
