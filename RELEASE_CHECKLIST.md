# Acceptance gates for a genuine 100% plan completion

Nothing below is automatically certified by this archive. Tick only after collecting evidence.

## Technical

- [ ] On target machine, `java -version`, `mvn -version`, `native-image --version` use a compatible GraalVM distribution.
- [ ] `mvn clean test` passes all tests including GraalPy, GraalJS, HashMap audit and integration.
- [ ] `npm install && npm run build` passes and frontend renders in browser.
- [ ] Manual full API regression and all `tests/test_cases.csv` observed outcomes recorded.
- [ ] Repeat two infinite loops; confirm next normal script still works.
- [ ] Validate blocked filesystem, subprocess, socket, host classes and absence of side effects.
- [ ] Complete ten comparison iterations and save real timings; both prices equal.
- [ ] Verify all Save/Load/Update/Delete/version conflict paths through UI.
- [ ] Native full Spring Boot executable **actually builds**, runs and passes all endpoints.
- [ ] Actual JVM vs native startup, executable size and memory measurements recorded.
- [ ] If full native fails, contingency JS binary labeled as fallback (does not satisfy full-native requirement).
- [ ] Inspect errors, residual sandbox risks and external network access.

## Team/process

- [ ] Create GitHub remote, set feature branches, invite all members and confirm accepted access.
- [ ] Merge actual PRs with reviews, test after merge, no accidental destructive changes.
- [ ] Tag and push v0.5, v0.7, v1.0 after meeting each milestone.
- [ ] Populate task board and bug sheet with truthful pass/fail/evidence links.
- [ ] Capture actual API and UI screenshots for slides.
- [ ] Replace presentation placeholders with observed images and benchmark charts.
- [ ] Rehearse both mid-review and final demo with the four members.
- [ ] Record individual demo video and submit deliverables; only the users can perform authorized uploads.

## Release status at ZIP creation

**Not verified**: external installations, GitHub invitations and merges, compilation on your machine, complete native AOT binary, successful automated tests, complete UI testing, observed benchmarks, screenshots, real video or submission. Code and reusable materials are supplied so these activities can be completed and evidenced without starting over.
