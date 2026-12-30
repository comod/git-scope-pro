package model;

import git4idea.repo.GitRepository;

public class MyModelBase {
    public TargetBranchMap targetBranchMap = null;

    public String customTabName;

    /** The toolbar toggles of the scope; null in scopes saved before scopes had their own. */
    public ScopeToggles.Saved toggles;

    public TargetBranchMap getTargetBranchMap() {
        return targetBranchMap;
    }

    public void setTargetBranchMap(TargetBranchMap targetBranch) {
        this.targetBranchMap = targetBranch;
    }

    public void addTargetBranch(GitRepository repo, String branch) {
        if (targetBranchMap == null) {
            targetBranchMap = TargetBranchMap.create();
        }
        targetBranchMap.add(repo, branch);
    }

    public String getCustomTabName() {
        return customTabName;
    }

    public void setCustomTabName(String customTabName) {
        this.customTabName = customTabName;
    }

    public ScopeToggles.Saved getSavedToggles() {
        return toggles;
    }

    public void setSavedToggles(ScopeToggles.Saved toggles) {
        this.toggles = toggles;
    }
}