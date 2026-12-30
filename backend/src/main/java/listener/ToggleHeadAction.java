package listener;

import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareAction;
import service.ViewService;

import java.util.Objects;

public class ToggleHeadAction extends DumbAwareAction {

    @Override
    public void actionPerformed(AnActionEvent e) {
        ViewService viewService = Objects.requireNonNull(e.getProject()).getService(ViewService.class);
        viewService.toggleActionInvoked();
    }
}
