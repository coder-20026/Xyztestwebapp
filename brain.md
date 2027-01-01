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

## Investigation: Firebase HTTP 400
- Root cause: abhi pata nahi (response body device par hi milegi)
- Request format sahi hai: accounts:signUp + {"returnSecureToken":true}
- Key: secret FIREBASE_API_KEY -> ORG_GRADLE_PROJECT_ env -> BuildConfig
- Purana label "Firebase login" sign-up aur token refresh dono ko cover karta tha
- Added: error code/message (redacted), alag step names, workflow key-format check
- Rules nahi badle. Build yahan nahi chala

## Phase 2
- Guard.kt: GuardActivity (1s tick: grayscale, lock, block), LockActivity (PIN), scheduled()
- config: locked, gray, pin{salt,hash: PBKDF2-SHA1 100k}, schedules/{video|gray|lock}{on,start,end}
- PIN se 15 minute unlock; 5 galat ke baad 60s wait
- Manual "off" chalu schedule ko override nahi karta
- Pending: history, watch time. Build/test nahi chala. HTTP 400 ka root cause pending
