package ink.windlively.dataflow.server.tunnel;

import com.jcraft.jsch.JSch;
import com.jcraft.jsch.KeyPair;
import ink.windlively.dataflow.server.entity.DataSourceDefinition;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.forward.AcceptAllForwardingFilter;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class SshTunnelTest {

    private static SshServer server;

    private static ServerSocket echoServer;

    private static String privateKey;

    @BeforeAll
    static void startServers() throws Exception {
        JSch jsch = new JSch();
        KeyPair pair = KeyPair.genKeyPair(jsch, KeyPair.RSA, 2048);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        pair.writePrivateKey(out);
        privateKey = out.toString(StandardCharsets.UTF_8);

        echoServer = new ServerSocket(0);
        Thread echo = new Thread(SshTunnelTest::serveEcho);
        echo.setDaemon(true);
        echo.start();

        server = SshServer.setUpDefaultServer();
        server.setHost("127.0.0.1");
        server.setPort(0);
        SimpleGeneratorHostKeyProvider hostKeys =
                new SimpleGeneratorHostKeyProvider(Files.createTempFile("df-hostkey", ".ser"));
        hostKeys.setAlgorithm("EC");
        server.setKeyPairProvider(hostKeys);
        server.setForwardingFilter(AcceptAllForwardingFilter.INSTANCE);
        server.setPasswordAuthenticator((username, password, session) ->
                "demo".equals(username) && "secret".equals(password));
        server.setPublickeyAuthenticator((username, key, session) -> "demo".equals(username));
        server.start();
    }

    @AfterAll
    static void stopServers() throws Exception {
        if (server != null) server.stop(true);
        if (echoServer != null) echoServer.close();
    }

    @Test
    void forwardsTrafficWithPrivateKey() throws Exception {
        DataSourceDefinition definition = definition("key");
        definition.setSshPrivateKey(privateKey);
        try (SshTunnel tunnel = SshTunnel.open(definition, "127.0.0.1", echoServer.getLocalPort())) {
            assertArrayEquals("ping".getBytes(StandardCharsets.UTF_8),
                    echo(tunnel.localPort(), "ping".getBytes(StandardCharsets.UTF_8)));
        }
    }

    @Test
    void forwardsTrafficWithPassword() throws Exception {
        DataSourceDefinition definition = definition("password");
        definition.setSshPassword("secret");
        try (SshTunnel tunnel = SshTunnel.open(definition, "127.0.0.1", echoServer.getLocalPort())) {
            assertArrayEquals("pong".getBytes(StandardCharsets.UTF_8),
                    echo(tunnel.localPort(), "pong".getBytes(StandardCharsets.UTF_8)));
        }
    }

    private static DataSourceDefinition definition(String auth) {
        DataSourceDefinition definition = new DataSourceDefinition();
        definition.setName("tunnel-test");
        definition.setSshHost("127.0.0.1");
        definition.setSshPort(String.valueOf(server.getPort()));
        definition.setSshUsername("demo");
        definition.setSshAuth(auth);
        return definition;
    }

    private static byte[] echo(int localPort, byte[] payload) throws IOException {
        try (Socket socket = new Socket("127.0.0.1", localPort)) {
            socket.setSoTimeout(5000);
            socket.getOutputStream().write(payload);
            socket.getOutputStream().flush();
            byte[] received = new byte[payload.length];
            new DataInputStream(socket.getInputStream()).readFully(received);
            return received;
        }
    }

    private static void serveEcho() {
        AtomicBoolean closed = new AtomicBoolean(false);
        while (!closed.get()) {
            try {
                Socket socket = echoServer.accept();
                byte[] buffer = new byte[256];
                int read = socket.getInputStream().read(buffer);
                if (read > 0) {
                    socket.getOutputStream().write(buffer, 0, read);
                    socket.getOutputStream().flush();
                }
                socket.close();
            } catch (IOException ex) {
                closed.set(echoServer.isClosed());
            }
        }
    }
}
