package ink.windlively.dataflow.server.tunnel;

import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import ink.windlively.dataflow.server.entity.DataSourceDefinition;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;

/**
 * 经由 SSH 跳板机建立的本地端口转发
 */
public final class SshTunnel implements AutoCloseable {

    private final Session session;

    private final int localPort;

    private SshTunnel(Session session, int localPort) {
        this.session = session;
        this.localPort = localPort;
    }

    public static SshTunnel open(DataSourceDefinition definition, String remoteHost, int remotePort)
            throws JSchException, IOException {
        Session session = null;
        try {
            JSch jsch = new JSch();
            int sshPort = sshPort(definition);
            if ("password".equalsIgnoreCase(definition.getSshAuth())) {
                session = jsch.getSession(definition.getSshUsername(), definition.getSshHost(), sshPort);
                session.setPassword(definition.getSshPassword());
                session.setConfig("PreferredAuthentications", "password,keyboard-interactive");
            } else {
                String passphrase = definition.getSshPassphrase();
                jsch.addIdentity("data-flow-" + definition.getName(),
                        definition.getSshPrivateKey().getBytes(StandardCharsets.UTF_8), null,
                        passphrase == null || passphrase.isBlank() ? null : passphrase.getBytes(StandardCharsets.UTF_8));
                session = jsch.getSession(definition.getSshUsername(), definition.getSshHost(), sshPort);
                session.setConfig("PreferredAuthentications", "publickey");
            }
            session.setConfig("StrictHostKeyChecking", "no");
            session.setServerAliveInterval(30_000);
            session.setServerAliveCountMax(3);
            session.connect(8_000);

            int localPort = freePort();
            session.setPortForwardingL(localPort, remoteHost, remotePort);
            return new SshTunnel(session, localPort);
        } catch (JSchException | IOException | RuntimeException ex) {
            if (session != null) session.disconnect();
            throw ex;
        }
    }

    public String localHost() {
        return "127.0.0.1";
    }

    public int localPort() {
        return localPort;
    }

    @Override
    public void close() {
        session.disconnect();
    }

    private static int sshPort(DataSourceDefinition definition) {
        String value = definition.getSshPort();
        if (value == null || value.isBlank()) return 22;
        return Integer.parseInt(value.trim());
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
