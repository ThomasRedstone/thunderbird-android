package com.fsck.k9.helper;


import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import androidx.annotation.VisibleForTesting;
import com.fsck.k9.mail.Address;
import com.fsck.k9.mail.Message;
import com.fsck.k9.mail.Message.RecipientType;
import net.thunderbird.components.core.logging.Logger;
import net.thunderbird.core.android.account.LegacyAccount;
import net.thunderbird.feature.mail.message.reader.api.domain.ReplyRecipients;
import net.thunderbird.feature.mail.message.reader.api.domain.ReplyRecipientsKt;


public class ReplyToParser {
    private final Logger logger;

    public ReplyToParser(Logger logger) {
        this.logger = logger;
    }

    public ReplyToAddresses getRecipientsToReplyTo(Message message, LegacyAccount account) {
        List<Address> to = ReplyRecipientsKt.replyToRecipients(
            orEmpty(message.getReplyTo()),
            orEmpty(ListHeaders.getListPostAddresses(message, logger)),
            orEmpty(message.getFrom()),
            orEmpty(message.getRecipients(RecipientType.TO)),
            list -> account.isAnIdentity(list.toArray(new Address[0]))
        );

        return new ReplyToAddresses(to.toArray(new Address[0]));
    }

    public ReplyToAddresses getRecipientsToReplyAllTo(Message message, LegacyAccount account) {
        ReplyRecipients<Address> recipients = ReplyRecipientsKt.replyAllRecipients(
            orEmpty(message.getReplyTo()),
            orEmpty(ListHeaders.getListPostAddresses(message, logger)),
            orEmpty(message.getFrom()),
            orEmpty(message.getRecipients(RecipientType.TO)),
            orEmpty(message.getRecipients(RecipientType.CC)),
            list -> account.isAnIdentity(list.toArray(new Address[0])),
            account::isAnIdentity
        );

        return new ReplyToAddresses(recipients.getTo(), recipients.getCc());
    }

    private static List<Address> orEmpty(Address[] addresses) {
        return addresses == null ? new ArrayList<>() : Arrays.asList(addresses);
    }

    public static class ReplyToAddresses {
        public final Address[] to;
        public final Address[] cc;

        @VisibleForTesting
        public ReplyToAddresses(List<Address> toAddresses, List<Address> ccAddresses) {
            to = toAddresses.toArray(new Address[toAddresses.size()]);
            cc = ccAddresses.toArray(new Address[ccAddresses.size()]);
        }

        @VisibleForTesting
        public ReplyToAddresses(Address[] toAddresses) {
            to = toAddresses;
            cc = new Address[0];
        }
    }

}
