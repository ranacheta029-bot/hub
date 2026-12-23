// Abdullah Mobile Hub - cloud sync and 5 AM Gmail report.
// Google Apps Script: free, runs on your own Google account, no server to rent.
// SETUP (one time, about 5 minutes):
// 1. Go to script.google.com > New project. Delete the sample code and paste this whole file.
// 2. Change TOKEN (any random text, 32 characters or more) and OWNER (your Gmail). Use the SAME token in the app Settings.
// 3. Project Settings (gear icon) > Time zone: (GMT+05:00) Pakistan / Karachi.
// 4. Choose setup from the function list and press Run once. Allow Gmail and Drive access.
// 5. Deploy > New deployment > Web app > Execute as: Me > Who has access: Anyone > Deploy.
//    Copy the Web app URL into the app Settings > Cloud.
const TOKEN = 'PASTE-A-LONG-RANDOM-TOKEN-HERE-32-CHARS-MIN';
const OWNER = 'your.gmail@gmail.com';
const BACKUP_NAME = 'abdullah-hub-backup.json';

function doPost(e) {
  try {
    const body = JSON.parse((e && e.postData && e.postData.contents) || '{}');
    if (!TOKEN || TOKEN.length < 32 || body.token !== TOKEN) return reply({ ok: false, error: 'unauthorized' });
    const props = PropertiesService.getScriptProperties();
    if (body.action === 'summary') {
      props.setProperty('SUMMARY', JSON.stringify({ day: String(body.day || ''), text: String(body.text || '').slice(0, 7000), at: new Date().toISOString() }));
      return reply({ ok: true });
    }
    if (body.action === 'alert') return reply(sendAlert(String(body.title || 'Alert'), String(body.text || '')));
    if (body.action === 'backup_put') return reply(putBackup(String(body.vault || '')));
    if (body.action === 'backup_get') return reply({ ok: true, vault: getBackup() });
    if (body.action === 'photo') return reply(sendPhoto(String(body.name || 'owner-access.jpg'), String(body.b64 || '')));
    return reply({ ok: false, error: 'unknown action' });
  } catch (err) {
    return reply({ ok: false, error: String(err) });
  }
}

function reply(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj)).setMimeType(ContentService.MimeType.JSON);
}

function sendAlert(title, text) {
  const props = PropertiesService.getScriptProperties();
  if (Date.now() - Number(props.getProperty('LAST_ALERT') || 0) < 10 * 60 * 1000) return { ok: true, sent: false, throttled: true };
  props.setProperty('LAST_ALERT', String(Date.now()));
  MailApp.sendEmail(OWNER, '[Alert] ' + title, text.slice(0, 4000));
  return { ok: true, sent: true };
}

function sendPhoto(name, b64) {
  const props = PropertiesService.getScriptProperties();
  if (!b64) return { ok: false, error: 'no photo' };
  if (Date.now() - Number(props.getProperty('LAST_PHOTO') || 0) < 60 * 1000) return { ok: true, sent: false, throttled: true };
  props.setProperty('LAST_PHOTO', String(Date.now()));
  const blob = Utilities.newBlob(Utilities.base64Decode(b64), 'image/jpeg', name);
  MailApp.sendEmail({ to: OWNER, subject: '[Owner access] ' + name, body: 'Someone tried the owner account in the app. The photo is attached.', attachments: [blob] });
  return { ok: true, sent: true };
}

function findBackup() {
  const it = DriveApp.getFilesByName(BACKUP_NAME);
  return it.hasNext() ? it.next() : null;
}

function putBackup(vault) {
  if (!vault) return { ok: false, error: 'empty backup' };
  const f = findBackup();
  if (f) f.setContent(vault); else DriveApp.createFile(BACKUP_NAME, vault, 'application/json');
  return { ok: true };
}

function getBackup() {
  const f = findBackup();
  return f ? f.getBlob().getDataAsString() : '';
}

// Runs every day at 5 AM (Karachi time). Sends the latest summary the phone pushed.
function dailyReport() {
  const props = PropertiesService.getScriptProperties();
  const today = Utilities.formatDate(new Date(), 'Asia/Karachi', 'yyyy-MM-dd');
  if (props.getProperty('LAST_REPORT') === today) return;
  const s = JSON.parse(props.getProperty('SUMMARY') || '{}');
  let text = s.text || 'No summary has reached the server from the phone yet.';
  if (s.day && s.day !== today) text = 'Latest summary is from ' + s.day + ' (the phone has not synced today).\n\n' + text;
  MailApp.sendEmail(OWNER, 'Daily report ' + today, text);
  props.setProperty('LAST_REPORT', today);
}

// Run once from the editor. Creates exactly one 5 AM trigger.
function setup() {
  ScriptApp.getProjectTriggers().forEach(t => { if (t.getHandlerFunction() === 'dailyReport') ScriptApp.deleteTrigger(t); });
  ScriptApp.newTrigger('dailyReport').timeBased().everyDays(1).atHour(5).create();
  return 'Daily 5 AM report scheduled';
}
