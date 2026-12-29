import com.icegreen.greenmail.store.MailFolder;
import com.icegreen.greenmail.user.GreenMailUser;
import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.ServerSetup;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Date;
import java.util.List;
import java.util.Properties;

/**
 * Throwaway mail server for the run-through: IMAPS and SMTPS with one test user and a seeded Inbox.
 * Args: bind-address keystore workdir imaps-port smtps-port.
 * It rewrites workdir/state.txt once a second (folder counts, SMTP-received count, subjects) and executes
 * one-line commands appended to workdir/cmd.txt: "deliver COUNT PREFIX" adds COUNT messages to the Inbox.
 */
public class RunthroughServer {
    static GreenMail gm;
    static GreenMailUser user;
    static Session session = Session.getInstance(new Properties());
    static int serial = 0;

    public static void main(String[] a) throws Exception {
        String ip = a[0];
        Path work = Path.of(a[2]);
        System.setProperty("greenmail.tls.keystore.file", a[1]);
        System.setProperty("greenmail.tls.keystore.password", "rtpass1");
        System.setProperty("greenmail.tls.key.password", "rtpass1");
        gm = new GreenMail(new ServerSetup[] {
            new ServerSetup(Integer.parseInt(a[3]), ip, "imaps"),
            new ServerSetup(Integer.parseInt(a[4]), ip, "smtps")});
        gm.start();
        user = gm.setUser("test@greenmail.test", "test", "rt-password-1");
        var hm = gm.getManagers().getImapHostManager();
        for (String f : new String[] {"Archive", "Sent", "Drafts", "Trash"}) hm.createMailbox(user, f);
        deliver(8, "Run-through message");
        Path cmd = work.resolve("cmd.txt");
        Files.deleteIfExists(cmd);
        Files.writeString(work.resolve("ready"), "ready\n");
        while (true) {
            if (Files.exists(cmd)) {
                List<String> lines = Files.readAllLines(cmd);
                Files.delete(cmd);
                for (String l : lines) run(l.trim());
            }
            writeState(work);
            Thread.sleep(500);
        }
    }

    static void run(String line) throws Exception {
        String[] p = line.split(" ", 3);
        if (p[0].equals("deliver")) deliver(Integer.parseInt(p[1]), p.length > 2 ? p[2] : "Extra");
    }

    static void deliver(int n, String prefix) throws Exception {
        for (int i = 0; i < n; i++) {
            int k = ++serial;
            MimeMessage m = new MimeMessage(session);
            m.setFrom(new InternetAddress("alice" + k + "@greenmail.test", "Alice Test " + k));
            m.setRecipients(Message.RecipientType.TO, "test@greenmail.test");
            m.setSubject(prefix + " " + k);
            m.setSentDate(new Date(System.currentTimeMillis() - (long) (10000 - k) * 60_000L));
            m.setText("Body of " + prefix + " " + k + ".\nSecond line.");
            user.deliver(m);
        }
    }

    static void writeState(Path work) throws Exception {
        var hm = gm.getManagers().getImapHostManager();
        StringBuilder b = new StringBuilder();
        for (MailFolder f : hm.listMailboxes(user, "*")) {
            b.append("folder ").append(f.getName()).append(' ').append(f.getMessageCount()).append('\n');
            if (f.getMessageCount() <= 50) {
                for (var sm : f.getMessages()) {
                    try {
                        b.append("  subject ").append(f.getName()).append(" | ")
                            .append(sm.getMimeMessage().getSubject()).append('\n');
                    } catch (Exception e) {
                        // folder changed under us; the next tick will be right
                    }
                }
            }
        }
        var received = gm.getReceivedMessages();
        b.append("smtpReceived ").append(received.length).append('\n');
        for (var m : received) {
            b.append("  smtp | ").append(m.getSubject()).append(" | ").append(String.valueOf(GreenMailUtilBody.of(m)).replace('\n', ' ')).append(" | to ").append(java.util.Arrays.toString(m.getAllRecipients())).append('\n');
        }
        // the SMTP envelope: who really got a copy (a Bcc is in no header, only in the delivery)
        for (var addr : new String[] {"bob@greenmail.test", "carol@greenmail.test", "dave@greenmail.test"}) {
            try {
                var u = gm.getUserManager().getUserByEmail(addr);
                if (u == null) continue;
                for (var sm : hm.getInbox(u).getMessages()) {
                    b.append("  delivered | ").append(addr).append(" | ").append(sm.getMimeMessage().getSubject()).append('\n');
                }
            } catch (Exception e) {
                // mailbox changed under us; the next tick will be right
            }
        }
        Path tmp = work.resolve("state.tmp");
        Files.writeString(tmp, b.toString());
        Files.move(tmp, work.resolve("state.txt"), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    static class GreenMailUtilBody {
        static String of(MimeMessage m) {
            try {
                return com.icegreen.greenmail.util.GreenMailUtil.getBody(m).trim();
            } catch (Exception e) {
                return "?";
            }
        }
    }
}
