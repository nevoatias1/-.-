# Reporting rule

At the end of every task, output the final report as ONE fenced code block
(plain text inside), so it can be copied with a single click.
Do not use triple backticks inside the report.

Use exactly this structure:

PHASE: <phase name>
STATUS: DONE / PARTIAL / BLOCKED
SUMMARY: <2-3 lines>
CHANGES:
- <what changed and why>
FILES:
- <path> (+added -removed)
TESTS:
- <test name>: PASS/FAIL
VERIFICATION:
- <check>: PASS/FAIL/NOT RUN (reason)
ASSUMPTIONS:
- <assumption>
OPEN ISSUES:
- <anything unresolved, or "none">
GIT: <committed/pushed? normally "nothing committed or pushed">