## Summary & Root Cause
- **Related issue(s)**: Closes # / Fixes #
- **Root cause & scope**: Briefly explain why the bug happened or what capability this change adds, and which Android components/files are touched.

## Testing Environment & Hardware
- **Device & OS**: (e.g., Android 14 phone, Meta Quest / Horizon OS, API level)
- **Tested with**:
  - [ ] Unit tests only
  - [ ] Real USB OTG hardware (`VID:PID`, device name, PC client OS):

## AI-Assistance Disclosure
- [ ] No AI tools were used
- [ ] AI tools assisted — I have personally audited every line of the diff for concurrency, USB permission/descriptor lifecycle, resource cleanup, and edge cases

## Verification Checklist
- [ ] `./gradlew testDebugUnitTest` passes with 0 failures
- [ ] USB permission, descriptor parsing, and concurrency/thread lifecycle audited
- [ ] No swallowed errors or silent fallbacks hiding real USB failures
- [ ] Regression/unit tests added for the new behavior or bug fix
- [ ] No hardcoded local paths, secrets, tokens, or personal data

> All pull requests require maintainer review and explicit approval before merging.
