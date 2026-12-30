package utils;

import com.intellij.diff.DiffContext;
import com.intellij.diff.DiffContextEx;
import com.intellij.diff.DiffExtension;
import com.intellij.diff.FrameDiffTool;
import com.intellij.diff.requests.DiffRequest;
import org.jetbrains.annotations.NotNull;

/** Connects a {@link ScopeDiffChain} to the diff that shows it. */
public class ScopeDiffExtension extends DiffExtension {

    @Override
    public void onViewerCreated(@NotNull FrameDiffTool.DiffViewer viewer, @NotNull DiffContext context,
                                @NotNull DiffRequest request) {
        ScopeDiffChain chain = context.getUserData(ScopeDiffChain.KEY);
        if (chain != null && context instanceof DiffContextEx contextEx) chain.setReopen(contextEx::reopenDiffRequest);
    }
}
