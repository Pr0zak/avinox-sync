# Upload a Play bundle to a Google Play track.
# Usage: uv run --with google-api-python-client --with google-auth python3 tools/play_upload.py <aab> <track> <draft|completed> <release name> [notes.txt]
# notes.txt: the release's "What's new" (en-US), at most 500 characters.
# Needs the Play service account key at ~/.config/play/service-account.json (never in git).
import sys
from google.oauth2 import service_account
from googleapiclient.discovery import build
from googleapiclient.http import MediaFileUpload
PKG = "io.github.pr0zak.zevosync"
aab, track, status, name = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4]
notes = open(sys.argv[5], encoding="utf-8").read().strip() if len(sys.argv) > 5 else None
if notes is not None and len(notes) > 500:
    sys.exit(f"notes are {len(notes)} characters; Play allows 500")
creds = service_account.Credentials.from_service_account_file(
    "/home/spider/.config/play/service-account.json",
    scopes=["https://www.googleapis.com/auth/androidpublisher"])
ap = build("androidpublisher", "v3", credentials=creds, cache_discovery=False)
edit = ap.edits().insert(packageName=PKG, body={}).execute()["id"]
b = ap.edits().bundles().upload(packageName=PKG, editId=edit,
    media_body=MediaFileUpload(aab, mimetype="application/octet-stream", resumable=True)).execute()
print("uploaded versionCode", b["versionCode"], "sha256", b.get("sha256", "")[:16])
ap.edits().tracks().update(packageName=PKG, editId=edit, track=track, body={
    "track": track,
    "releases": [{"name": name, "versionCodes": [str(b["versionCode"])], "status": status,
                  **({"releaseNotes": [{"language": "en-US", "text": notes}]} if notes else {})}]}).execute()
r = ap.edits().commit(packageName=PKG, editId=edit).execute()
print("committed edit", r["id"])
t = ap.edits().insert(packageName=PKG, body={}).execute()["id"]
print(ap.edits().tracks().get(packageName=PKG, editId=t, track=track).execute())
ap.edits().delete(packageName=PKG, editId=t).execute()
