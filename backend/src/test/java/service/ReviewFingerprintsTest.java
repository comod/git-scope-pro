package service;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class ReviewFingerprintsTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void stampFollowsSizeAndTimestamp() throws Exception {
        File file = folder.newFile();
        Files.writeString(file.toPath(), "a");
        long timestamp = file.lastModified();
        String stamp = ReviewFingerprints.stamp(file);
        assertEquals(stamp, ReviewFingerprints.stamp(file));
        file.setLastModified(timestamp - 10_000);
        assertNotEquals("other timestamp", stamp, ReviewFingerprints.stamp(file));
        Files.writeString(file.toPath(), "ab");
        file.setLastModified(timestamp);
        assertNotEquals("other size", stamp, ReviewFingerprints.stamp(file));
    }

    @Test
    public void submoduleStampFollowsItsHead() throws Exception {
        File submodule = folder.newFolder("sub");
        File gitDir = folder.newFolder("modules", "sub");
        Files.writeString(submodule.toPath().resolve(".git"), "gitdir: ../modules/sub\n");
        File head = new File(gitDir, "HEAD");
        Files.writeString(head.toPath(), "1111");
        String stamp = ReviewFingerprints.stamp(submodule);
        Files.writeString(submodule.toPath().resolve("new.txt"), "x");
        assertEquals("only the checked-out commit counts", stamp, ReviewFingerprints.stamp(submodule));
        head.setLastModified(head.lastModified() - 10_000);
        assertNotEquals(stamp, ReviewFingerprints.stamp(submodule));
    }

    @Test
    public void hashDependsOnContentOnly() throws Exception {
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", sha1("abc"));
        assertEquals(sha1("abc"), sha1("abc"));
        assertNotEquals(sha1("abc"), sha1("abd"));
    }

    private static String sha1(String content) throws Exception {
        return ReviewFingerprints.sha1(new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void parsesTreeListing() throws Exception {
        assertEquals(Map.of("src/My File.java", "aaa", "sub", "bbb", "tab\tname", "ccc"),
                ReviewFingerprints.parseTree(List.of(
                        "100644 blob aaa\tsrc/My File.java",
                        "160000 commit bbb\tsub",
                        "100644 blob ccc\t\"tab\\tname\"")));
    }
}
