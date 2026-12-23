package relicrider;

import static org.junit.Assert.*;

import com.badlogic.gdx.audio.AudioDevice;
import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

/**
 * Shutting down while the device blocks in writeSamples: the caller's join times out, and the device used to be
 * disposed under the running write. The fake's write blocks until the test opens its latch, so no sound hardware
 * and no timing decides the outcome.
 */
public class WindAudioTest {
    private static final long JOIN_MS = 20;

    /** A device whose writes block until `release` opens; records who disposed it and whether a write was running. */
    private static final class BlockedDevice {
        final CountDownLatch writing = new CountDownLatch(1), release = new CountDownLatch(1),
                disposed = new CountDownLatch(1);
        final AtomicInteger disposals = new AtomicInteger();
        volatile boolean inWrite, disposedInWrite;
        volatile Thread writer, disposer;

        final AudioDevice device = (AudioDevice) Proxy.newProxyInstance(AudioDevice.class.getClassLoader(),
                new Class<?>[] {AudioDevice.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "writeSamples": write(); return null;
                        case "dispose": dispose(); return null;
                        default: throw new UnsupportedOperationException(method.getName());
                    }
                });

        private void write() throws InterruptedException {
            writer = Thread.currentThread();
            inWrite = true;
            writing.countDown();
            try { release.await(); } finally { inWrite = false; }
        }

        private void dispose() {
            disposedInWrite |= inWrite;
            disposer = Thread.currentThread();
            disposals.incrementAndGet();
            disposed.countDown();
        }

        void assertStillOpen() {
            assertTrue("the write is still blocked", inWrite);
            assertEquals("disposed under a running write", 0, disposals.get());
        }

        void assertDisposedByWriter() throws InterruptedException {
            assertTrue("never disposed", disposed.await(5, TimeUnit.SECONDS));
            writer.join(5000);
            assertFalse("the audio thread ended", writer.isAlive());
            assertEquals(1, disposals.get());
            assertSame("disposed by the audio thread", writer, disposer);
            assertFalse("disposed under a running write", disposedInWrite);
        }
    }

    @Test(timeout = 20000) public void aBlockedWriteFinishesBeforeTheDeviceIsDisposed() throws Exception {
        BlockedDevice d = new BlockedDevice();
        try {
            WindAudio audio = new WindAudio(d.device, JOIN_MS);
            d.writing.await();
            audio.dispose();   // returns with the write still blocked: the wait is bounded
            d.assertStillOpen();
            d.release.countDown();
            d.assertDisposedByWriter();
        } finally {
            d.release.countDown();
        }
    }

    @Test(timeout = 20000) public void anInterruptedCallerKeepsItsInterruptAndLeavesTheDeviceToTheWriter() throws Exception {
        BlockedDevice d = new BlockedDevice();
        try {
            WindAudio audio = new WindAudio(d.device, JOIN_MS);
            d.writing.await();
            Thread.currentThread().interrupt();
            audio.dispose();
            assertTrue("interrupt status kept", Thread.interrupted());   // also clears it for the waits below
            d.assertStillOpen();
            d.release.countDown();
            d.assertDisposedByWriter();
        } finally {
            d.release.countDown();
        }
    }
}
