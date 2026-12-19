package local.tvbox.home;

import android.content.Context;
import android.util.Base64;
import java.io.*;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

/**
 * Minimal adb client for the box's own adbd (127.0.0.1:5555), so the launcher can run shell commands
 * without a computer. The first connection shows "Allow debugging?" on the TV; tick "Always allow".
 */
class LocalAdb implements Closeable {
    static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f,
        OKAY = 0x59414b4f, WRTE = 0x45545257, CLSE = 0x45534c43;

    static class Msg { int cmd, arg0, arg1; byte[] data; }

    private final Socket sock = new Socket();
    private DataInputStream in;
    private OutputStream out;

    /** Blocking. Waits up to a minute for the on-screen approval on first use. */
    static LocalAdb connect(Context c) throws Exception {
        LocalAdb a = new LocalAdb();
        try { a.handshake(keys(c)); }
        catch (Exception e) { a.close(); throw e; }
        return a;
    }

    private void handshake(KeyPair k) throws Exception {
        sock.connect(new InetSocketAddress("127.0.0.1", 5555), 2000);
        sock.setSoTimeout(60000);
        in = new DataInputStream(sock.getInputStream());
        out = sock.getOutputStream();
        send(CNXN, 0x01000000, 4096, "host::\0".getBytes("UTF-8"));
        boolean signed = false, offered = false;
        while (true) {
            Msg m = read();
            if (m.cmd == CNXN) return;
            if (m.cmd != AUTH) throw new IOException("unexpected adb reply");
            if (!signed) { send(AUTH, 2, 0, sign(k.getPrivate(), m.data)); signed = true; }
            else if (!offered) { send(AUTH, 3, 0, publicKey((RSAPublicKey) k.getPublic())); offered = true; }
            else throw new IOException("debugging not allowed");
        }
    }

    /** Blocking. Runs one shell command and returns what it printed. */
    String shell(String cmd) throws IOException {
        send(OPEN, 1, 0, ("shell:" + cmd + "\0").getBytes("UTF-8"));
        ByteArrayOutputStream got = new ByteArrayOutputStream();
        while (true) {
            Msg m = read();
            if (m.cmd == WRTE) { got.write(m.data); send(OKAY, 1, m.arg0, new byte[0]); }
            else if (m.cmd == CLSE) { send(CLSE, 1, m.arg0, new byte[0]); return got.toString("UTF-8"); }
        }
    }

    @Override public void close() {
        try { sock.close(); } catch (IOException e) { /* already gone */ }
    }

    private void send(int cmd, int arg0, int arg1, byte[] data) throws IOException {
        int sum = 0;
        for (byte b : data) sum += b & 0xff;
        ByteBuffer h = ByteBuffer.allocate(24 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        h.putInt(cmd).putInt(arg0).putInt(arg1).putInt(data.length).putInt(sum).putInt(~cmd).put(data);
        out.write(h.array());
        out.flush();
    }

    private Msg read() throws IOException {
        byte[] head = new byte[24];
        in.readFully(head);
        ByteBuffer h = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
        Msg m = new Msg();
        m.cmd = h.getInt(); m.arg0 = h.getInt(); m.arg1 = h.getInt();
        int len = h.getInt();
        if (len < 0 || len > 1 << 20) throw new IOException("bad adb message");
        m.data = new byte[len];
        in.readFully(m.data);
        return m;
    }

    // ------------------------------------------------------------------ keys

    private static KeyPair keys(Context c) throws Exception {
        File priv = new File(c.getFilesDir(), "adbkey"), pub = new File(c.getFilesDir(), "adbkey.pub");
        KeyFactory f = KeyFactory.getInstance("RSA");
        if (priv.exists() && pub.exists())
            return new KeyPair(f.generatePublic(new X509EncodedKeySpec(bytes(pub))),
                f.generatePrivate(new PKCS8EncodedKeySpec(bytes(priv))));
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair k = g.generateKeyPair();
        try (OutputStream o = new FileOutputStream(priv)) { o.write(k.getPrivate().getEncoded()); }
        try (OutputStream o = new FileOutputStream(pub)) { o.write(k.getPublic().getEncoded()); }
        return k;
    }

    private static byte[] bytes(File f) throws IOException {
        byte[] b = new byte[(int) f.length()];
        try (DataInputStream i = new DataInputStream(new FileInputStream(f))) { i.readFully(b); }
        return b;
    }

    /** adbd's token is already a SHA-1 sized digest: prefix the DigestInfo and sign it raw. */
    private static byte[] sign(PrivateKey key, byte[] token) throws Exception {
        byte[] info = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};
        Signature s = Signature.getInstance("NONEwithRSA");
        s.initSign(key);
        s.update(info);
        s.update(token);
        return s.sign();
    }

    /** Android's public key layout: words, -1/n mod 2^32, modulus, R^2 mod n, exponent; base64 + name. */
    private static byte[] publicKey(RSAPublicKey k) throws IOException {
        BigInteger n = k.getModulus(), word = BigInteger.ONE.shiftLeft(32);
        ByteBuffer b = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64);
        b.putInt(word.subtract(n.mod(word).modInverse(word)).intValue());
        putLittle(b, n);
        putLittle(b, BigInteger.ONE.shiftLeft(4096).mod(n));
        b.putInt(k.getPublicExponent().intValue());
        return (Base64.encodeToString(b.array(), Base64.NO_WRAP) + " tvbox-home\0").getBytes("UTF-8");
    }

    private static void putLittle(ByteBuffer b, BigInteger v) {
        byte[] big = v.toByteArray();
        for (int i = 0; i < 256; i++) b.put(i < big.length ? big[big.length - 1 - i] : 0);
    }
}
