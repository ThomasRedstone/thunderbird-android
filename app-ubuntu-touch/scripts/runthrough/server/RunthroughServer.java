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
 * Args: bind-address keystore workdir imaps-port smtps-port [design]. "design" seeds the design comparison's mailbox
 * (design/README.md) instead of the eight run-through messages.
 * It rewrites workdir/state.txt once a second (folder counts, SMTP-received count, subjects) and executes
 * one-line commands appended to workdir/cmd.txt: "deliver COUNT PREFIX" adds COUNT messages to the Inbox;
 * "deliverhtml KB SUBJECT" adds one synthetic HTML newsletter of about KB kilobytes with inline images.
 * "password NEW" changes the test user's password, so the app's saved one is refused until it is updated. Every
 * password check of the test user (IMAP LOGIN or AUTHENTICATE, SMTP AUTH) is counted in state.txt as "authAccepted N"
 * and "authRefused N".
 */
public class RunthroughServer {
    static GreenMail gm;
    static GreenMailUser user;
    static Session session = Session.getInstance(new Properties());
    static int serial = 0;
    static volatile String previousPassword;
    static final java.util.concurrent.atomic.AtomicInteger authAccepted = new java.util.concurrent.atomic.AtomicInteger();
    static final java.util.concurrent.atomic.AtomicInteger authRefused = new java.util.concurrent.atomic.AtomicInteger();
    static final int CLIENT_IDLE_MS = 30 * 60 * 1000;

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
        // GreenMail drops a client after 30 s without a command. On a loaded PC the app can take longer than that to
        // store one FETCH's messages before it sends the next command on the same connection, and then reads
        // end-of-stream. Real servers wait far longer (RFC 3501 5.4: an IMAP autologout timer is at least 30 minutes;
        // RFC 5321 4.5.3.2 gives SMTP 5 minutes or more), so the test server waits as long. Set before "ready", so
        // every connection the app opens gets it.
        gm.getImaps().setClientSocketTimeout(CLIENT_IDLE_MS);
        gm.getSmtps().setClientSocketTimeout(CLIENT_IDLE_MS);
        user = gm.setUser("test@greenmail.test", "test", "rt-password-1");
        countLogins();
        var hm = gm.getManagers().getImapHostManager();
        for (String f : new String[] {"Archive", "Sent", "Drafts", "Trash"}) hm.createMailbox(user, f);
        // An optional sixth argument "design" seeds the design comparison's mailbox (seedDesign) instead of the
        // run-through's eight plain messages.
        if (a.length > 5 && a[5].equals("design")) seedDesign(hm);
        else deliver(8, "Run-through message");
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

    /**
     * Counts the test user's password checks. GreenMail checks a login by looking the user up by login name and calling
     * its authenticate, so the user under the login "test" is replaced by one that counts and passes everything else
     * through. The lookup by address (SMTP delivery) keeps the original user.
     */
    @SuppressWarnings("unchecked")
    static void countLogins() throws Exception {
        var um = gm.getManagers().getUserManager();
        var field = um.getClass().getDeclaredField("loginToUser");
        field.setAccessible(true);
        var byLogin = (java.util.Map<String, GreenMailUser>) field.get(um);
        GreenMailUser inner = byLogin.get(user.getLogin());
        if (inner == null) throw new IllegalStateException("no user under the login " + user.getLogin());
        byLogin.put(user.getLogin(), new CountingUser(inner));
    }

    static class CountingUser implements GreenMailUser {
        final GreenMailUser inner;

        CountingUser(GreenMailUser inner) { this.inner = inner; }

        @Override public void authenticate(String password) throws com.icegreen.greenmail.user.UserException {
            try {
                inner.authenticate(password);
                authAccepted.incrementAndGet();
            } catch (com.icegreen.greenmail.user.UserException | RuntimeException e) {
                authRefused.incrementAndGet();
                // what was refused, without printing any password: its length, whether it is the password in force
                // before the last "password" command (a client still on the old one), and whether it holds the old or
                // the current one inside it (text typed next to what a field already held)
                String before = previousPassword;
                String current = inner.getPassword();
                boolean given = password != null;
                System.err.println("auth refused: length " + (given ? password.length() : -1)
                    + ", current password length " + current.length()
                    + ", equals the previous password: " + (before != null && before.equals(password))
                    + ", contains the previous: " + (given && before != null && password.contains(before))
                    + ", contains the current: " + (given && password.contains(current)));
                throw e;
            }
        }

        @Override public String getEmail() { return inner.getEmail(); }
        @Override public String getLogin() { return inner.getLogin(); }
        @Override public void deliver(com.icegreen.greenmail.mail.MovingMessage m) { inner.deliver(m); }
        @Override public void deliver(MimeMessage m) { inner.deliver(m); }
        @Override public void create() { inner.create(); }
        @Override public void delete() { inner.delete(); }
        @Override public String getPassword() { return inner.getPassword(); }
        @Override public void setPassword(String p) { inner.setPassword(p); }
        @Override public String getQualifiedMailboxName() { return inner.getQualifiedMailboxName(); }
        @Override public boolean equals(Object o) { return o instanceof CountingUser c ? inner.equals(c.inner) : inner.equals(o); }
        @Override public int hashCode() { return inner.hashCode(); }
        @Override public String toString() { return inner.toString(); }
    }

    static void run(String line) throws Exception {
        String[] p = line.split(" ", 3);
        if (p[0].equals("deliver")) deliver(Integer.parseInt(p[1]), p.length > 2 ? p[2] : "Extra");
        if (p[0].equals("deliverhtml")) deliverHtml(Integer.parseInt(p[1]), p.length > 2 ? p[2] : "Newsletter");
        if (p[0].equals("password") && p.length > 1) {
            previousPassword = user.getPassword();
            user.setPassword(p[1]);
            System.err.println("password changed: length " + p[1].length());
        }
    }

    /**
     * Delivers one synthetic HTML newsletter of about KB kilobytes of HTML: nested tables of product rows, inline
     * styles, and a dozen inline PNG images (multipart/related, referenced by cid). Nothing in it is real mail.
     */
    static void deliverHtml(int kb, String subject) throws Exception {
        java.util.Random rnd = new java.util.Random(42);
        int images = 12;
        StringBuilder h = new StringBuilder("<html><head><style>td{font-family:Arial;font-size:13px}</style></head>"
            + "<body style=\"background:#f4f4f4\"><table width=\"640\" align=\"center\" cellpadding=\"0\" cellspacing=\"0\">");
        int row = 0;
        while (h.length() < kb * 1024) {
            h.append("<tr><td style=\"padding:8px;border-bottom:1px solid #ddd\"><table width=\"100%\"><tr>");
            h.append("<td width=\"120\"><img src=\"cid:img").append(row % images).append("@synthetic.test\" width=\"100\" height=\"100\" alt=\"Product ").append(row).append("\"></td>");
            h.append("<td><b style=\"color:#336699\">Synthetic product ").append(row).append("</b><br>");
            for (int w = 0; w < 30; w++) h.append(Integer.toString(rnd.nextInt(1 << 30), 36)).append(w % 6 == 5 ? ". " : " ");
            h.append("<br><a href=\"https://example.invalid/p/").append(row).append("?utm=").append(rnd.nextInt(99999)).append("\">Buy now</a></td>");
            h.append("<td width=\"80\" align=\"right\"><span style=\"font-size:18px\">").append(row % 90 + 9).append(".99</span></td>");
            h.append("</tr></table></td></tr>\n");
            row++;
        }
        h.append("</table></body></html>");
        jakarta.mail.internet.MimeMultipart related = new jakarta.mail.internet.MimeMultipart("related");
        jakarta.mail.internet.MimeBodyPart body = new jakarta.mail.internet.MimeBodyPart();
        body.setContent(h.toString(), "text/html; charset=utf-8");
        related.addBodyPart(body);
        for (int i = 0; i < images; i++) {
            byte[] png = noisePng(rnd, 100);
            jakarta.mail.internet.MimeBodyPart img = new jakarta.mail.internet.MimeBodyPart(
                new jakarta.mail.internet.InternetHeaders(), new byte[0]);
            img.setDataHandler(new jakarta.activation.DataHandler(new jakarta.mail.util.ByteArrayDataSource(png, "image/png")));
            img.setHeader("Content-ID", "<img" + i + "@synthetic.test>");
            img.setDisposition("inline");
            related.addBodyPart(img);
        }
        int k = ++serial;
        MimeMessage m = new MimeMessage(session);
        m.setFrom(new InternetAddress("news" + k + "@greenmail.test", "Synthetic News"));
        m.setRecipients(Message.RecipientType.TO, "test@greenmail.test");
        m.setSubject(subject + " " + k);
        m.setSentDate(new Date());
        m.setContent(related);
        m.saveChanges();
        user.deliver(m);
    }

    static byte[] noisePng(java.util.Random rnd, int size) throws Exception {
        java.awt.image.BufferedImage im = new java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) im.setRGB(x, y, rnd.nextInt(1 << 24));
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(im, "png", out);
        return out.toByteArray();
    }

    /**
     * The mailbox the design comparison (design/README.md) captures on both apps: a mix of unread, starred, HTML and
     * attachment messages in the Inbox at fixed offsets from now, and a few folders, two of them nested, with unread
     * messages so the folder list shows counts. Every name and address is made up; nothing in it is real mail.
     */
    static void seedDesign(com.icegreen.greenmail.imap.ImapHostManager hm) throws Exception {
        String d = ".";
        for (String f : new String[] {"Work", "Work" + d + "Projects", "Work" + d + "Projects" + d + "Alpha", "Personal"}) {
            hm.createMailbox(user, f);
        }
        long min = 60_000L;
        MailFolder inbox = hm.getInbox(user);
        append(inbox, design("Alice Johnson", "alice", "Quarterly report draft",
            "Hi,\n\nThe draft of the quarterly report is attached. Could you look at the figures in section 3 before Friday?\n\nThanks,\nAlice",
            "report-q4.pdf", "application/pdf"), false, false, 25 * min);
        append(inbox, design("Bob Smith", "bob", "Team lunch on Friday?",
            "Shall we try the new place on the corner? Booking for six at 12:30 unless anyone objects.", null, null), false, true, 130 * min);
        append(inbox, designHtml(), true, false, 300 * min);
        append(inbox, design("Carol White", "carol", "Re: Holiday plans",
            "Sounds good to me. I can drive on the Saturday and we can share the rest.\n\n> Are we still on for the coast?", null, null),
            true, true, 26 * 60 * min);
        append(inbox, design("Receipts Co", "billing", "Invoice #2026-114",
            "Your invoice for December is ready. Amount due: 42.00. Nothing to do if you pay by direct debit.", null, null),
            true, false, 2 * 24 * 60 * min);
        append(inbox, design("Dave Brown", "dave", "Meeting notes",
            "Notes from Tuesday:\n1. Release moved to the 14th\n2. Docs owner: Erin\n3. Next sync in two weeks", null, null),
            false, false, 3 * 24 * 60 * min);
        append(inbox, design("Erin Green", "erin", "Photos from the weekend",
            "A couple of photos from the walk. The second one came out best.", "walk.png", "image/png"), true, false, 5 * 24 * 60 * min);
        append(inbox, design("Server Admin", "admin", "Welcome to the test server",
            "This mailbox holds made-up messages for screenshots.", null, null), true, false, 9 * 24 * 60 * min);
        MailFolder work = hm.getFolder(user, "Work");
        append(work, design("Frank Black", "frank", "Budget sign-off", "Signed off; see you Monday.", null, null), false, false, 4 * 60 * min);
        append(work, design("Grace Hall", "grace", "Rota for January", "The January rota is up on the wiki.", null, null), true, false, 50 * 60 * min);
        MailFolder projects = hm.getFolder(user, "Work" + d + "Projects");
        append(projects, design("Heidi King", "heidi", "Kick-off agenda", "Agenda for the kick-off is below.", null, null), false, false, 6 * 60 * min);
        MailFolder alpha = hm.getFolder(user, "Work" + d + "Projects" + d + "Alpha");
        append(alpha, design("Ivan Lee", "ivan", "Alpha build 3", "Build 3 is out for testing.", null, null), false, false, 8 * 60 * min);
        append(alpha, design("Ivan Lee", "ivan", "Alpha build 2", "Build 2 is out for testing.", null, null), true, false, 80 * 60 * min);
        MailFolder personal = hm.getFolder(user, "Personal");
        append(personal, design("Judy Moss", "judy", "Book club", "Next month's book is on the shelf by the door.", null, null), true, false, 70 * 60 * min);
        append(hm.getFolder(user, "Archive"), design("Alice Johnson", "alice", "Old thread", "Archived.", null, null), true, false, 40 * 24 * 60 * min);
    }

    static void append(MailFolder folder, MimeMessage m, boolean seen, boolean flagged, long ageMillis) throws Exception {
        Date when = new Date(System.currentTimeMillis() - ageMillis);
        m.setSentDate(when);
        m.saveChanges();
        jakarta.mail.Flags flags = new jakarta.mail.Flags();
        if (seen) flags.add(jakarta.mail.Flags.Flag.SEEN);
        if (flagged) flags.add(jakarta.mail.Flags.Flag.FLAGGED);
        folder.appendMessage(m, flags, when);
    }

    static MimeMessage design(String name, String local, String subject, String text, String file, String type) throws Exception {
        MimeMessage m = new MimeMessage(session);
        m.setFrom(new InternetAddress(local + "@example.test", name));
        m.setRecipients(Message.RecipientType.TO, "test@greenmail.test");
        m.setSubject(subject);
        if (file == null) {
            m.setText(text);
            return m;
        }
        jakarta.mail.internet.MimeMultipart mixed = new jakarta.mail.internet.MimeMultipart("mixed");
        jakarta.mail.internet.MimeBodyPart body = new jakarta.mail.internet.MimeBodyPart();
        body.setText(text);
        mixed.addBodyPart(body);
        jakarta.mail.internet.MimeBodyPart part = new jakarta.mail.internet.MimeBodyPart();
        byte[] bytes = type.equals("image/png") ? noisePng(new java.util.Random(7), 64)
            : "%PDF-1.4\n% made-up attachment for screenshots\n%%EOF\n".repeat(200).getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        part.setDataHandler(new jakarta.activation.DataHandler(new jakarta.mail.util.ByteArrayDataSource(bytes, type)));
        part.setFileName(file);
        part.setDisposition("attachment");
        mixed.addBodyPart(part);
        m.setContent(mixed);
        return m;
    }

    static MimeMessage designHtml() throws Exception {
        MimeMessage m = new MimeMessage(session);
        m.setFrom(new InternetAddress("news@example.test", "Weekly Digest"));
        m.setRecipients(Message.RecipientType.TO, "test@greenmail.test");
        m.setSubject("Your weekly digest");
        String html = "<html><body style=\"font-family:sans-serif\">"
            + "<h1 style=\"color:#2a6ebb\">This week</h1>"
            + "<p>Three things worth reading, picked for the screenshots.</p>"
            + "<table cellpadding=\"8\" style=\"border-collapse:collapse\">"
            + "<tr><td style=\"background:#e8f0fb\"><b>1.</b></td><td><a href=\"https://example.invalid/a\">Gardening in winter</a></td></tr>"
            + "<tr><td style=\"background:#e8f0fb\"><b>2.</b></td><td><a href=\"https://example.invalid/b\">A short history of the postbox</a></td></tr>"
            + "<tr><td style=\"background:#e8f0fb\"><b>3.</b></td><td><a href=\"https://example.invalid/c\">Ten soups for January</a></td></tr>"
            + "</table><p style=\"color:#666;font-size:12px\">You get this because you made it up.</p></body></html>";
        jakarta.mail.internet.MimeMultipart alt = new jakarta.mail.internet.MimeMultipart("alternative");
        jakarta.mail.internet.MimeBodyPart plain = new jakarta.mail.internet.MimeBodyPart();
        plain.setText("This week: Gardening in winter; A short history of the postbox; Ten soups for January.");
        alt.addBodyPart(plain);
        jakarta.mail.internet.MimeBodyPart rich = new jakarta.mail.internet.MimeBodyPart();
        rich.setContent(html, "text/html; charset=utf-8");
        alt.addBodyPart(rich);
        m.setContent(alt);
        return m;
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
        b.append("authAccepted ").append(authAccepted.get()).append('\n');
        b.append("authRefused ").append(authRefused.get()).append('\n');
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
