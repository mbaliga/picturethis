# Play Console answers

Checked against the code of version 0.1.0 (1). Check again if a permission or library is added.

## Data safety form

| Question | Answer |
| --- | --- |
| Does your app collect or share any of the required user data types? | No |
| Is all of the user data collected by your app encrypted in transit? | Not asked after "No" |
| Do you provide a way for users to request that their data is deleted? | Not asked after "No". Projects can be deleted in the app |

Why "No" is true: Play counts data as collected when it leaves the phone. The app has no internet permission. CI fails the build if the release manifest gains one.

## App content

| Item | Answer |
| --- | --- |
| Privacy policy | Needs a public web address. The text is in `docs/PRIVACY.md` |
| Ads | No |
| App access | All of it works without signing in |
| Target audience | 13 and over |
| Content rating questionnaire | Category: utility. No to every content question |
| News, health, finance, government | No to all |
| Photo and video permissions | Not needed. The app uses the system photo picker and asks for no media permission |
| Foreground services, exact alarms, full-screen intents | None |
| AI-generated content | No. There is no generative model |

## Permissions in the release

`android.permission.CAMERA` only, plus the app-private `com.asoc.picturethis.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` that AndroidX adds.

## Still needed for the listing

- Phone screenshots from a real phone (the CI ones show a drawn test scene).
- A 1024 × 500 feature graphic.
- The privacy policy on a public page.
