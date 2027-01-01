# Family Control (brain.md mein jodein)
- Android: Remote.kt (anonymous auth, 15s polling, cached config, whitelist catalog)
- WebApp: admin-webapp/index.html (static, no build). Rules: firebase/database.rules.json
- DB: pairing/{code}=uid; devices/{uid}/{name,lastSeen,config/{blocked,items}}
- Done: pairing, whitelist (4 types), device-wise add/delete, Start/Stop
- Pending: schedules, grayscale, app lock + PIN, history, watch-time graphs
- Limits: har channel ke latest 50 uploads; Shorts = 3 min tak (anumaan); player ke YouTube links bahar khul sakte hain

## Fix: blank screen aur pairing
- onChange register hote hi current state deta hai; onPause par hat jata hai
- Pairing code dialog ki jagah banner mein; pair hote hi hat jata hai
- Connection errors banner mein (URL/token bina); retry 5s se 60s backoff
- Home aur Shorts mein empty/error state, tap se retry
- Ek channel fail ho to baaki channels load hote hain; load fail hone par purani list hata di jati hai
- Build: is environment mein nahi chala; GitHub Actions se verify karna hai
