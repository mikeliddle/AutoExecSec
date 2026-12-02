# Native task interface

## Platform and mode

Android / Operate. Material 3 interaction and layout conventions take precedence over decorative expression. The app is an approval tool, not a delivery-performance dashboard.

## Visual system

System sans-serif through Material's title/body/label roles. Cool mineral light surfaces and a blue primary action; explicit dark scheme with light blue action roles. Colors are referenced through Material roles in screens; the only literal palette values are centralized in `ReminderTheme.kt`.

The product display name is Auto ExecSec. Compact windows use five labeled navigation destinations: Queue, Schedule, Announce, People, and Templates. At 700 dp the same destinations move to a navigation rail. Tab landing screens have no in-app Back or Close control; review and editor steps retain a way back. Reading/forms have a 760 dp maximum width, scroll vertically and respect system bars/keyboard insets. Material buttons, switches, filter chips, dialogs, progress indicators and snackbars preserve Android-native affordances.

## Hierarchy

The queue leads with the next preparation action, then a phone readiness summary and the frozen message rows. A blocked review links to phone setup. Appointment and send times are explicitly labeled, with zone, exact phone number and segment count. SIM details appear only for multiple SIMs or a missing/nonmatching approved subscription. Uncertain outcomes say to check messaging history before sending again and offer no resend control.

People and Schedule lead with labeled, editable rows and an adjacent Import button. Compact People rows place names together and the phone below; wider rows use three columns. Schedule has native calendar/time/person pickers, optional group members and an explicit captured zone. Rows can be added/deleted. Valid file selection and secondary CSV paste save automatically, with an explicit result rather than another Save step. People imports merge into Saved people without replacing unsaved manual rows. Schedule imports persist only normalized, encrypted, unapproved rows and restore on reopening; replacing unsaved appointment edits requires confirmation. Invalid imports preserve saved data and drafts. Import alone never authorizes sending. Cell errors stay beside the relevant field. Editing a saved person returns to the table without changing their stable identity.

Entry/import is preparation, not authorization. Review shows normalized recipient choices and rendered values, followed by an explicit approval button and confirmation dialog, without a separate consent checkbox. Calendar and clock-face controls serve both table entry and review edits; the clock follows Android's 12/24-hour preference. Batch lead time is visible in both steps. Unsaved appointment edits block approval. Back to table retains source edits. Group number/reply visibility is disclosed in the final confirmation, without a separate Shared conversation note; exact frozen values and SIM/permission blockers remain visible.

Announcements is distinct from appointment schedules and shared group MMS: one private SMS per unique number. Composition leads with message and recipient selection; templates/pacing and secondary explanations expand on demand. Full consent/carrier/privacy notices remain visible at review. A saved Announcement template reuses the appointment renderer without overwriting appointment preferences; appointment-only fields block preview. Review freezes every rendered message, unique number, SIM, segment count, delay and expiry. Pacing is never carrier permission or guaranteed timing/delivery. Carrier acknowledgment and final confirmation remain required; consent responsibility is part of that confirmation rather than a separate checkbox. Outcomes and stop-remaining controls stay on this surface; Queue links active Announcements.

Queue has one primary preparation action; the no-reminders date form is expandable. Setup progressively discloses templates, night-before prompts, privacy/retention and diagnostics while keeping capability blockers and legitimate permission requests visible. A sole active SIM is selected internally without a label or chooser; dual-SIM choice and no-SIM diagnostics remain. Dangerous changes retain confirmation dialogs; errors use dismissible snackbars.

Appointment name controls open an inline search of saved People, initially unfiltered. Results show phone numbers and IDs when otherwise indistinguishable; choosing a result retains its stable identity through review and back, including group members. Routine automatic-import, frozen-preview and batch-lead explanatory copy is omitted from the main flow; actionable errors, validation and explicit approval remain.

## State and privacy

Templates is a primary destination alongside Queue, Schedule, Announcements and People; Setup is reached via the app-bar gear and contextual sending blockers. The template list opens a fill-and-copy view with labeled fields and a live preview. Insertable suggestions name supported appointment fields. Schedule review can load the same definitions for the current batch without changing defaults. Supported fields are resolved per reminder, case-insensitively; additional or unavailable values are entered once per batch, never guessed. Fill-and-copy remains manual. Deleting definitions and discarding edits require confirmation. Filled values are not saved as template preferences; approved messages keep their exact rendered text.

Background diagnostics distinguish current scheduling blockers from recorded past interruptions. Recheck, message-outcome review and explicit dismissal provide recovery without resetting outcomes or retrying uncertain messages. Setup links to Android app settings and refreshes on return; Samsung battery guidance is conditional advice, not a diagnosis.

Busy controls are disabled and a linear indicator is shown. First load shows a progress indicator; empty states explain the next valid action. Capability failure is visible, and no device SMS capability is inferred from the presence of an APK.

Sensitive views use `FLAG_SECURE`. The optional credential screen protects viewing without weakening unattended dispatch after first unlock. Generic OS notifications stay outside the app-private visual/data surface.

Table/composition drafts stay in ViewModel memory across navigation and configuration changes, not process death. No sensitive draft is written to an unencrypted SavedState/Bundle. Saved settings, recipients, encrypted audit history and approved queues keep existing storage and reapproval rules; branding adds no database migration.

## Evidence boundary

The implementation is native Compose, not a web preview. Earlier authorized Huawei/Samsung evidence applies to its identified older APKs. Current table/navigation/import/confirmation interactions are exercised with offline Robolectric Compose tests at phone/tablet sizes and a 1.6x-font phone configuration, not a connected phone or pixel review. No emulator/AVD is available locally. Pixel appearance, TalkBack and broader visual/accessibility review remain unverified. No device action is authorized for this interface update; see [validation evidence](docs/validation.md).
