package android.app;
import android.os.Bundle;
import android.os.Parcelable;
import android.net.Uri;
import java.util.ArrayList;
import java.util.List;
public final class Notification {
    public static final String EXTRA_TITLE = "android.title", EXTRA_BIG_TEXT = "android.bigText", EXTRA_TEXT = "android.text", EXTRA_TEXT_LINES = "android.textLines";
    public static final String EXTRA_MESSAGES = "android.messages", EXTRA_HISTORIC_MESSAGES = "android.messages.historic", EXTRA_CONVERSATION_TITLE = "android.conversationTitle", EXTRA_MESSAGING_PERSON = "android.messagingUser";
    public static final String CATEGORY_CALL = "call";
    public String category;
    public Bundle extras = new Bundle();
    public PendingIntent contentIntent;
    public static final int VISIBILITY_SECRET = -1;
    public long when = System.currentTimeMillis();
    private String channel;
    public String getChannelId() { return channel; }
    public static final class BigTextStyle {
        CharSequence text;
        public BigTextStyle bigText(CharSequence t) { text = t; return this; }
    }
    public static final class Action {
        public static final class Builder {
            public Builder(int icon, CharSequence title, PendingIntent action) {}
            public Action build() { return new Action(); }
        }
    }
    public static final class Builder {
        private final Notification n = new Notification();
        public Builder(android.content.Context c, String channel) { n.channel = channel; }
        public Builder setSmallIcon(int icon) { return this; }
        public Builder setContentTitle(CharSequence s) { n.extras.putCharSequence(EXTRA_TITLE, s); return this; }
        public Builder setContentText(CharSequence s) { n.extras.putCharSequence(EXTRA_TEXT, s); return this; }
        public Builder setStyle(BigTextStyle style) { n.extras.putCharSequence(EXTRA_BIG_TEXT, style.text); return this; }
        public Builder setContentIntent(PendingIntent p) { n.contentIntent = p; return this; }
        public Builder setWhen(long when) { n.when = when; return this; }
        public Builder setOngoing(boolean ongoing) { return this; }
        public Builder setOnlyAlertOnce(boolean once) { return this; }
        public Builder addAction(Action a) { return this; }
        public Builder setVisibility(int visibility) { return this; }
        public Notification build() { return n; }
    }
    public static final class MessagingStyle {
        public static final class Message {
            private final CharSequence text;
            private final long timestamp;
            private final Person sender;
            private String mime;
            private Uri uri;
            public Message(CharSequence text, long timestamp, Person sender) { this.text=text; this.timestamp=timestamp; this.sender=sender; }
            public CharSequence getText() { return text; }
            public long getTimestamp() { return timestamp; }
            public Person getSenderPerson() { return sender; }
            public String getDataMimeType() { return mime; }
            public Uri getDataUri() { return uri; }
            public Message setData(String mime, Uri uri) { this.mime=mime; this.uri=uri; return this; }
            // Host-only fixture encoding; the platform owns real bundle decoding.
            public Bundle fixtureBundle() { Bundle b=new Bundle(); b.putParcelable("message",new Encoded(this)); return b; }
            private static final class Encoded implements Parcelable { final Message m; Encoded(Message m){this.m=m;} }
            public static List<Message> getMessagesFromBundleArray(Parcelable[] bundles) {
                List<Message> out=new ArrayList<>();
                if (bundles!=null) for(Parcelable p:bundles) if(p instanceof Bundle) {
                    Encoded value=((Bundle)p).getParcelable("message",Encoded.class);
                    if(value!=null)out.add(value.m);
                }
                return out;
            }
        }
    }
}
