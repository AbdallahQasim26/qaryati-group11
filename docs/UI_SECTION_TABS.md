# Account and administration section tabs

`admin.html` and `review.html` now show one major panel at a time. Existing panel
IDs, forms, input names, handlers, pagination and backend contracts remain intact.
Switching sections hides DOM nodes instead of recreating them, so drafts, filters,
loaded comparisons and pagination survive a round trip through other tabs.
The normal logout/account-change code still clears private data when appropriate.

| Page | Canonical hash | Existing panel ID / supported old hash |
| --- | --- | --- |
| Admin | `#overview` (default) | `overview` |
| Admin | `#users` | `users` |
| Admin | `#contributions` | `contributions` |
| Admin | `#quality` | `quality` |
| Admin | `#activity` | `audit` |
| Account | `#account` (default) | `accountSection`; `loginForm` / `registerForm` still select their auth mode |
| Account | `#edit-request` | `editorSection` |
| Account | `#my-requests` | `mineSection` |
| Account | `#review-queue` | `reviewSection` |
| Account | `#permissions` | `adminSection` |

`js/section-tabs.js` owns the shared presentation controller. Mark each top link
with `data-tab-target="key"`, its section with `data-tab-panel="key"`, and the
navigation bar with `data-tab-list`. Panel IDs remain stable for existing scripts;
optional `data-tab-aliases` adds further hashes. The page supplies a default tab
and `isAvailable(key)` policy. The account page derives availability from the
server-confirmed session; ordinary members get account/edit/my-requests, reviewers
also get review-queue, and administrators also get permissions. The Admin page
keeps its authenticated ADMIN gate around the entire dashboard.

The controller handles initial hashes, clicks, in-panel hash shortcuts, browser
history, active state and focus. Clicking a tab uses `history.pushState` and emits
the existing hash-change notification without a document reload. Unknown/missing
hashes use the default panel and normalize the URL. Known but unavailable account
links show the account/login panel with the existing permission notice, retaining
the requested hash so a permitted login can open it. Roles still come from the
server and every mutation is authorized by the unchanged backend.

Tabs have tablist/tab/tabpanel roles, selected state, stable ARIA relationships
and a single Tab stop in the tab bar. In Arabic RTL, Left moves to the next tab
visually left, Right moves right; Home/End select first/last. Enter/Space activate
the focused tab. Tab exits the bar into the selected panel. Inactive panels use
native `hidden`, removing them and their controls from layout, screen readers and
keyboard traversal. Pointer/keyboard tab activation keeps focus on the tab;
in-panel shortcuts focus the new panel. A session-driven change cannot leave
focus inside a hidden panel. Reduced-motion preference disables the short fade.

The account page has a persistent page heading outside its panels; the existing
auth heading is now an h2, preserving a visible, coherent heading hierarchy when
another panel is selected. `css/site.css` supplies shared compact segmented-pill
styles and mobile wrapping; `css/admin.css` retains page-specific cards and a
denser recent-activity summary. Existing Arabic content and design tokens remain.

## Browser verification and manual checks

The existing owned PostgreSQL browser runner exercises the real forms and APIs:

```powershell
.\scripts\test-local.ps1 -BrowserTests
```

Workflow tests now choose a tab before interacting with its controls; they do
not bypass visibility or modify application state to submit hidden forms.
`scripts/tab-browser-checks.mjs` adds hash/legacy-link coverage, RTL keyboard
navigation, Back/Forward without reload, state retention, role restrictions,
reduced motion, and phone/tablet/desktop accessibility checks. No development
database, dependency, migration or backend functionality change is needed.

Verified on 2026-11-06: Java 25 build and all **224 Java tests** passed without
failures, errors or skips. The full browser suite passed **114 checks**, including
seven new tab-navigation checks. Accessibility/layout audits passed at 390, 768
and 1440 px; screenshots were visually reviewed. The owned PostgreSQL cluster and
temporary app were stopped. Final local log: `target/tabs-final-verification.log`.
Screenshots include `target/browser-results/tabs-account-overview.png` and
`target/browser-results/design/tabs-*.png`. These artifacts remain ignored by Git.

For a manual pass:

1. Open each canonical hash and old hash above, then reload; verify one panel and
   one highlighted tab. Try a missing/invalid hash and browser Back/Forward.
2. Type a draft or filter, switch away and back; verify its state remains. Submit
   a contribution, review evidence with a reason, search/page users and audit,
   and change a disposable account's role/state as authorized.
3. Use Tab, Shift+Tab, Left/Right, Home/End, Enter and Space. Check focus remains
   visible and hidden panel controls cannot receive keyboard focus.
4. Check 390 px and desktop widths, plus reduced-motion preference. Test visitor,
   editor, verifier, admin and logged-out states; restricted hashes must never
   expose management/review panels, and logout must clear private form data.
