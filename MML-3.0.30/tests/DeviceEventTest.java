package vip.thatiam.mml3;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.lang.reflect.Field;
import java.util.Comparator;
import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/** Actual receiver, worker, filter and file serializer, using host Android doubles. */
public final class DeviceEventTest {
    private static int checks;
    private static void check(boolean ok, String message) { checks++; if (!ok) throw new AssertionError(message); }
    private static LogStore.Page page(Logger logger, boolean filter) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<LogStore.Page> result = new AtomicReference<>();
        logger.page(filter, (p,e)->{result.set(p); done.countDown();});
        check(done.await(5, TimeUnit.SECONDS) && result.get()!=null,"page returned");
        return result.get();
    }
    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("mml-device-events");
        Context c = new Context(); Logger logger = Logger.get(c);
        Field field = Logger.class.getDeclaredField("worker"); field.setAccessible(true);
        ThreadPoolExecutor worker = (ThreadPoolExecutor)field.get(logger);
        try {
            check(c.receiverRegistrations==1,"one application receiver");
            c.systemEvent(Intent.ACTION_SCREEN_OFF);
            check(page(logger,false).rows.isEmpty() && c.keyguard.queries==0,"no logging or lock query before setup");
            logger.prefs.edit().putString("folder",Uri.forPath("/tree/"+directory.toAbsolutePath()).toString()).apply();
            c.keyguard.showing=false; c.keyguard.locked=false;
            c.systemEvent(Intent.ACTION_SCREEN_OFF);
            c.keyguard.showing=true; c.keyguard.locked=true;
            c.systemEvent(Intent.ACTION_SCREEN_ON);
            c.keyguard.showing=false; c.keyguard.locked=false;
            c.systemEvent(Intent.ACTION_USER_PRESENT);
            c.systemEvent(Intent.ACTION_POWER_CONNECTED);
            c.systemEvent(Intent.ACTION_POWER_DISCONNECTED);
            c.systemEvent("unrelated");
            LogStore.Page full = page(logger,false);
            check(full.rows.size()==6,"five device records plus one session warning");
            String[] titles = {"Power disconnected","Power connected","User present (unlocked)","Screen on (lock screen)","Screen off (unlocked)"};
            for(int i=0;i<titles.length;i++) {
                LogRecord r = full.rows.get(i).record;
                check(LogRecord.DEVICE.equals(r.kind) && titles[i].equals(r.title),"ordered full event "+i);
                check(!r.visibleIn(true) && r.visibleIn(false),"device event hidden from Notifications");
                check(r.displayRow(false).startsWith(r.marker() + "\u00a0" + titles[i]),"compact preview prioritizes event name");
                check(r.canDelete() && !r.canNotify(),"device delete but no reminder");
                String encoded = new String(r.bytes(), StandardCharsets.UTF_8);
                LogRecord parsed=LogRecord.parse(encoded.substring(0,encoded.length()-1));
                check(parsed!=null && parsed.kind.equals(r.kind) && parsed.title.equals(r.title) && parsed.body.equals(r.body),"plain-text round trip");
            }
            check(full.rows.get(4).record.body.contains("Device unlocked"),"screen off does not falsely imply lock");
            check(full.rows.get(3).record.body.contains("Lock screen showing") && full.rows.get(3).record.body.contains("Device locked"),"observed lock state");
            check(c.keyguard.queries==6,"two lock queries per screen/presence event, none for power");
            check(page(logger,true).rows.size()==1,"Notifications contains only session warning");
            c.keyguard.showing=true; c.keyguard.locked=false;
            LogRecord swipeLock=Logger.deviceEvent(c,Intent.ACTION_SCREEN_ON);
            check(swipeLock.title.equals("Screen on (lock screen)") && swipeLock.body.contains("Device unlocked"),"swipe-only lock screen distinguished from credential lock");
            c.keyguard.showing=false; c.keyguard.locked=true;
            LogRecord credentialLock=Logger.deviceEvent(c,Intent.ACTION_SCREEN_ON);
            check(credentialLock.title.equals("Screen on (device locked)"),"credential-locked device distinguished from visible lock screen");
            check(c.getContentResolver().listings==0,"no file enumeration for small event batch");
            c.keyguard.fail=true; c.systemEvent(Intent.ACTION_SCREEN_ON);
            check(page(logger,false).rows.get(0).record.body.equals("Lock state unknown."),"failed keyguard query still records event");
            c.keyguard.fail=false; c.missingKeyguard=true; c.systemEvent(Intent.ACTION_USER_PRESENT);
            check(page(logger,false).rows.get(0).record.body.equals("Lock state unknown."),"missing keyguard still records event");
            check(c.shutdown().await(),"shared receiver still saves at shutdown");
            List<String> lines=new ArrayList<>();
            try(java.util.stream.Stream<Path> paths=Files.list(directory)) {
                for(Path f:paths.filter(p->Retention.managed(p.getFileName().toString())).collect(Collectors.toList())) lines.addAll(Files.readAllLines(f));
            }
            check(lines.size()==8,"all admitted records saved");
            check(LogRecord.parse(lines.get(0)).kind.equals(LogRecord.SESSION),"startup warning first");
            for(int i=1;i<lines.size();i++)check(LogRecord.DEVICE.equals(LogRecord.parse(lines.get(i)).kind),"device file kind valid");
            check(c.receiverRegistrations==1,"no additional registration while logging");
            System.out.println("PASS: native device event registration, ordered admission, observed lock state, filters and shutdown: "+checks+" assertions (host doubles).");
        } finally {
            worker.shutdown(); worker.awaitTermination(5,TimeUnit.SECONDS);
            try(java.util.stream.Stream<Path> paths=Files.walk(directory)) { for(Path path:paths.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) Files.deleteIfExists(path); }
        }
    }
}
