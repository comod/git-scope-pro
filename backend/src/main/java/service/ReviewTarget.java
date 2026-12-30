package service;

import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;

/**
 * A changed file in the scope it is reviewed in. Captured when the file is shown, so a mark lands in
 * that scope even when another one is selected later.
 *
 * @param scope        key of the repository, branch and target
 * @param path         repository-relative path
 * @param root         repository root
 * @param basePath     repository-relative path in the base revision; null for a new file
 * @param baseRevision base commit of the diff; empty for a new file
 */
public record ReviewTarget(@NotNull String scope, @NotNull String path, @NotNull File file, @NotNull VirtualFile root,
                           @Nullable String basePath, @NotNull String baseRevision) {
}
