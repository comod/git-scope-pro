package service;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vcs.VcsException;
import com.intellij.openapi.vfs.InvalidVirtualFileAccessException;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.io.DigestUtil;
import com.intellij.vcsUtil.VcsFileUtil;
import git4idea.commands.Git;
import git4idea.commands.GitCommand;
import git4idea.commands.GitLineHandler;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;

/** Reads the stamps and fingerprints that {@link ReviewedFilesService} compares with a {@link ReviewMark}. */
final class ReviewFingerprints {
    private static final String NONE = "-";

    private ReviewFingerprints() {}

    /** Reads files through the VFS: a saved document can reach the disk later. */
    static @NotNull String stamp(@NotNull ReviewTarget target) {
        VirtualFile file = virtualFile(target.file());
        return target.baseRevision() + ":" + (file != null ? file.getLength() + ":" + file.getTimeStamp() : stamp(target.file()));
    }

    /** Null for a directory or a deleted file. */
    private static @Nullable VirtualFile virtualFile(@NotNull File file) {
        VirtualFile virtualFile = LocalFileSystem.getInstance().findFileByIoFile(file);
        return virtualFile != null && virtualFile.isValid() && !virtualFile.isDirectory() ? virtualFile : null;
    }

    /**
     * Size and timestamp of a file, {@code 0:0} when it does not exist. A submodule directory keeps
     * both when it moves to another commit, so its HEAD and HEAD reflog stand in for it.
     */
    static @NotNull String stamp(@NotNull File file) {
        Path gitDir = file.isDirectory() ? gitDir(file.toPath()) : null;
        if (gitDir == null) return file.length() + ":" + file.lastModified();
        File head = gitDir.resolve("HEAD").toFile();
        File log = gitDir.resolve("logs").resolve("HEAD").toFile();
        return head.length() + ":" + head.lastModified() + ":" + log.length() + ":" + log.lastModified();
    }

    /** The git directory of a checked-out submodule, or null. Its {@code .git} file reads {@code gitdir: <path>}. */
    private static Path gitDir(Path directory) {
        Path git = directory.resolve(".git");
        if (Files.isDirectory(git)) return git;
        if (!Files.isRegularFile(git)) return null;
        try {
            String link = Files.readString(git).trim();
            return link.startsWith("gitdir:") ? directory.resolve(link.substring("gitdir:".length()).trim()) : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Content hash of a file, the checked-out commit of a submodule, or a constant for a deleted file. Slow. */
    static @NotNull String currentContent(@NotNull Project project, @NotNull File file) throws IOException, VcsException {
        if (file.isDirectory()) {
            if (gitDir(file.toPath()) == null) return NONE;
            GitLineHandler handler = new GitLineHandler(project, file, GitCommand.REV_PARSE);
            handler.addParameters("HEAD");
            return Git.getInstance().runCommand(handler).getOutputOrThrow().trim();
        }
        VirtualFile virtualFile = virtualFile(file);
        if (virtualFile == null) return NONE;
        try (InputStream in = virtualFile.getInputStream()) {
            return sha1(in);
        } catch (InvalidVirtualFileAccessException e) {
            throw new IOException(e);
        }
    }

    static @NotNull String sha1(@NotNull InputStream in) throws IOException {
        MessageDigest digest = DigestUtil.sha1();
        byte[] buffer = new byte[64 * 1024];
        for (int read; (read = in.read(buffer)) >= 0; ) digest.update(buffer, 0, read);
        return HexFormat.of().formatHex(digest.digest());
    }

    /**
     * Blob id (commit id for a submodule) of each target's file in its base revision, so a base that
     * moved without touching the file keeps the mark. Slow. A target whose base cannot be read is absent.
     */
    static @NotNull Map<ReviewTarget, String> baseContents(@NotNull Project project,
                                                           @NotNull Collection<ReviewTarget> targets) {
        record Tree(VirtualFile root, String revision) {}
        Map<ReviewTarget, String> result = new HashMap<>();
        Map<Tree, List<ReviewTarget>> byTree = new HashMap<>();
        for (ReviewTarget target : targets) {
            if (target.basePath() == null) result.put(target, NONE);
            else byTree.computeIfAbsent(new Tree(target.root(), target.baseRevision()), t -> new ArrayList<>()).add(target);
        }
        byTree.forEach((tree, inTree) -> {
            try {
                Map<String, String> ids = new HashMap<>();
                List<String> paths = inTree.stream().map(ReviewTarget::basePath).distinct().toList();
                for (List<String> chunk : VcsFileUtil.chunkArguments(paths)) {
                    GitLineHandler handler = new GitLineHandler(project, tree.root(), GitCommand.LS_TREE);
                    handler.addParameters(tree.revision());
                    handler.endOptions();
                    handler.addParameters(chunk);
                    ids.putAll(parseTree(Git.getInstance().runCommand(handler).getOutputOrThrow().lines().toList()));
                }
                for (ReviewTarget target : inTree) {
                    result.put(target, ids.getOrDefault(target.basePath(), NONE));
                }
            } catch (VcsException e) {
                ReviewedFilesService.LOG.debug("Could not read the base " + tree.revision() + " in " + tree.root().getPath(), e);
            }
        });
        return result;
    }

    /** Path to object id from {@code git ls-tree} lines: {@code <mode> <type> <id>\t<path>}. */
    static @NotNull Map<String, String> parseTree(@NotNull List<String> lines) throws VcsException {
        Map<String, String> ids = new HashMap<>();
        for (String line : lines) {
            int tab = line.indexOf('\t');
            if (tab < 0) continue;
            String[] fields = line.substring(0, tab).split(" ");
            try {
                ids.put(VcsFileUtil.unescapeGitPath(line.substring(tab + 1)), fields[fields.length - 1]);
            } catch (IllegalStateException e) {
                throw new VcsException(e);
            }
        }
        return ids;
    }
}
