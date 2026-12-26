# Issue 跟踪：GitHub

本仓库的 issue 和规格存放在 [today-tech/infra-services 的 GitHub Issues](https://github.com/today-tech/infra-services/issues)。在仓库根目录使用 `gh`。

## 常用操作

- 发布到 issue tracker：`gh issue create --title "..." --body "..."`。多行正文用 `--body-file -` 从 heredoc 读取。
- 读取工单：`gh issue view <number> --json number,title,body,labels,comments`。
- 列出 issue：`gh issue list --state open --json number,title,body,labels,comments`；按需加 `--label` 或调整 `--state`。
- 关联子 issue：使用 `gh issue create --parent <parent> ...`，或用 `gh issue edit <parent> --add-sub-issue <child>` 关联已有 issue（`gh` 2.94+）。旧版本可用 `gh api --method POST repos/{owner}/{repo}/issues/<parent>/sub_issues -F sub_issue_id=<child-db-id>`。如果无法创建子 issue 关系，在子 issue 正文首行写 `Part of #<parent>`。
- 评论：`gh issue comment <number> --body "..."`。
- 添加或移除标签：`gh issue edit <number> --add-label "..."` 或 `--remove-label "..."`。
- 关闭：`gh issue close <number> --comment "..."`。

## Pull request

**PRs as a request surface: no.**

若设为 `yes`，外部 PR 与 issue 共用分流标签和状态。用 `gh pr view <number> --comments` 和 `gh pr diff <number>` 查阅，用 `gh pr comment`、`gh pr edit` 或 `gh pr close` 更新。列出待分流的外部 PR 时，用 `gh api --paginate 'repos/{owner}/{repo}/pulls?state=open'`，排除 `author_association` 为 `OWNER`、`MEMBER` 或 `COLLABORATOR` 的 PR。GitHub 的 issue 和 PR 共用编号；查找裸编号时先用 `gh pr view`，再用 `gh issue view`。

## Wayfinder

- 地图：用标有 `wayfinder:map` 的 issue，正文记录 Notes、Decisions-so-far 和 Fog。
- 工单：关联为地图的子 issue，标记 `wayfinder:research`、`wayfinder:prototype`、`wayfinder:grilling` 或 `wayfinder:task`。无法建立子 issue 关系时，在地图正文的任务列表中添加链接，并在子 issue 正文首行写 `Part of #<map>`。
- 阻塞关系：用 `gh api --method POST repos/{owner}/{repo}/issues/<child>/dependencies/blocked_by -F issue_id=<blocker-db-id>` 添加。用 `gh api repos/{owner}/{repo}/issues/<n> --jq .id` 获取数据库 ID。如果无法使用原生依赖，在工单正文首行写 `Blocked by: #<n>, #<n>`；所有阻塞 issue 关闭后才可继续。
- 选取工单：按地图顺序选第一个未关闭、无负责人且无未关闭阻塞的子 issue。原生依赖通过 `issue_dependencies_summary.blocked_by` 判断；使用正文约定时查询 `Blocked by` 中各 issue 的状态。
- 认领：本轮首次写入使用 `gh issue edit <n> --add-assignee @me`。
- 完成：先用 `gh issue comment <n> --body "<answer>"` 记录结果，再用 `gh issue close <n>` 关闭，最后在地图的 Decisions-so-far 中补上摘要和链接。
