# Family Control (brain.md mein jodein)
- Android: Remote.kt (anonymous auth, 15s polling, cached config, whitelist catalog)
- WebApp: admin-webapp/index.html (static, no build). Rules: firebase/database.rules.json
- DB: pairing/{code}=uid; devices/{uid}/{name,lastSeen,config/{blocked,items}}
- Done: pairing, whitelist (4 types), device-wise add/delete, Start/Stop
- Pending: schedules, grayscale, app lock + PIN, history, watch-time graphs
- Limits: har channel ke latest 50 uploads; Shorts = 3 min tak (anumaan); player ke YouTube links bahar khul sakte hain
