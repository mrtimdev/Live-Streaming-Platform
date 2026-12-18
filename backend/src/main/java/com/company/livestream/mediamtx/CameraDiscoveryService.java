package com.company.livestream.mediamtx;

import com.company.livestream.exception.BadRequestException;
import com.company.livestream.stream.StreamMapper;
import org.springframework.stereotype.Service;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

@Service
public class CameraDiscoveryService {

    private static final int[] CAMERA_PORTS = {554, 8554};
    private static final int CONNECT_TIMEOUT_MS = 200;

    private final StreamMapper streamMapper;

    public CameraDiscoveryService(StreamMapper streamMapper) {
        this.streamMapper = streamMapper;
    }

    public DiscoveryResult discover(String requestedSubnet) {
        String subnet = resolvePrivateSubnet(requestedSubnet);
        List<ReachableEndpoint> found = new ArrayList<>();

        ExecutorService pool = Executors.newFixedThreadPool(32);
        try {
            List<Callable<ReachableEndpoint>> tasks = new ArrayList<>();
            for (int host = 1; host <= 254; host++) {
                String ip = subnet + "." + host;
                for (int port : CAMERA_PORTS) {
                    tasks.add(() -> probe(ip, port));
                }
            }
            List<Future<ReachableEndpoint>> futures = pool.invokeAll(tasks);
            for (Future<ReachableEndpoint> future : futures) {
                ReachableEndpoint cam = future.get();
                if (cam != null) {
                    found.add(cam);
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (Exception ignored) {
            // Return any cameras discovered before interruption
        } finally {
            pool.shutdownNow();
        }

        return new DiscoveryResult(subnet, found);
    }

    private ReachableEndpoint probe(String ip, int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(ip, port), CONNECT_TIMEOUT_MS);
            // An open socket alone cannot identify a camera, its protocol, or a media path.
            return new ReachableEndpoint(ip, port, false);
        } catch (Exception ex) {
            return null;
        }
    }

    private String resolvePrivateSubnet(String requestedSubnet) {
        String candidate = requestedSubnet != null ? requestedSubnet.strip() : "";
        if (candidate.isEmpty()) {
            candidate = subnetFromRtmpUrl();
        }
        if (candidate == null || !isPrivateSlash24Prefix(candidate)) {
            throw new BadRequestException("Provide a private LAN /24 subnet prefix (e.g. 192.168.0)");
        }
        return candidate;
    }

    private String subnetFromRtmpUrl() {
        try {
            String host = URI.create(streamMapper.getRtmpPublicUrl()).getHost();
            if (host == null) return null;
            String[] parts = host.split("\\.");
            if (parts.length == 4) {
                return parts[0] + "." + parts[1] + "." + parts[2];
            }
        } catch (Exception ignored) {
            // Ignore malformed URL
        }
        return null;
    }

    private boolean isPrivateSlash24Prefix(String prefix) {
        if (!prefix.matches("[0-9]{1,3}(\\.[0-9]{1,3}){2}")) return false;
        String[] parts = prefix.split("\\.");
        if (parts.length != 3) return false;
        try {
            int a = Integer.parseInt(parts[0]);
            int b = Integer.parseInt(parts[1]);
            int c = Integer.parseInt(parts[2]);
            if (a < 0 || a > 255 || b < 0 || b > 255 || c < 0 || c > 255) return false;
            return a == 10 || (a == 192 && b == 168) || (a == 172 && b >= 16 && b <= 31);
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    public record DiscoveryResult(String subnet, List<ReachableEndpoint> endpoints) {
    }

    public record ReachableEndpoint(String ip, int port, boolean verified) {
    }
}
