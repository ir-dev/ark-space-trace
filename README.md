<p align="center">
  <img src="android-app/store/feature-graphic-1024x500.png" alt="ARK's Space-Trace: three young astronauts looking over Earth, with a satellite and a golden orbit" width="820">
</p>

<p align="center">
  <img src="android-app/store/play-icon-512.png" alt="Ark Space Trace app icon" width="96">
</p>

<h3 align="center">Look up. Find the satellites. Understand the sky that runs our world.</h3>

<p align="center"><em>Inspired by a young explorer's ideas.</em></p>

---

**Ark Space Trace** is an Android app that helps children find real satellites in their own sky
and understand how they get there, why they stay up and what they do for us. It uses real orbit
data and the same kind of maths professionals use. Everything is explained in words a child can
follow, and it can be read aloud.

It is for curious children, roughly **6 to 12**. Younger explorers can read along with a grown-up,
and older ones can explore on their own.

## What children can do

### Find satellites in their own sky
Pick your town, hold the phone up to the sky and see which satellites are passing overhead right
now. You can turn on the camera to see the real sky behind them, or drag around a drawn sky
instead. The app shows which satellites might really be seen tonight, from where, and at what
time. It never points at the Sun, and it reminds children never to look at the Sun through the
phone.

### Fly around Earth in 3D
Spin a glowing day-and-night globe with every satellite, rocket part and piece of debris in the
app's catalogue. Tap any one to see its path around the planet and the line it traces over the
ground. Speed time up to watch a whole orbit in a minute. Five guided tours visit:

- **The International Space Station**, where people live and work
- **A team of navigation satellites** that circles the whole Earth so a phone knows where it is
- **A weather watcher** that hovers over one spot in the geostationary ring
- **Satellites that fly over the poles**, keeping step with the Sun
- **One satellite, many pieces**: what happened after a real collision in space

### Learn through 18 short lessons
Each lesson has pictures, a "Read it to me" voice that highlights each word as it speaks, and gentle
"Think about it" questions:

| | | |
|---|---|---|
| What is a satellite? | Staying in orbit | Getting to space |
| Families of orbits | What do satellites do? | Inside a satellite |
| Power and shadow | Talking across space | How satellite navigation helps a phone |
| Seeing Earth | Which way is it pointing? | The space station |
| Why satellites appear and disappear | How far away? | What is space debris? |
| Caring for space | How our app knows | Satellites and other lights |

### Experiment in six hands-on labs
- **Orbit lab**: launch a satellite. Too slow and it falls back, just right and it orbits, faster
  still and it escapes Earth.
- **Power lab**: move a satellite into sunlight and into Earth's shadow, and watch its battery.
- **Signal lab**: see when Earth blocks a radio signal, and how a relay satellite helps.
- **Finding the way**: discover how a phone uses signals from several satellites to work out where
  it is, and what goes wrong when a clock is off.
- **Distance lab**: find out how far away a satellite really is, and why the horizon matters.
- **Clean space lab**: try different plans for keeping orbits safe and tidy.

There are no timers, scores or streaks. Children try something, see what happens and read why.

### Explore real objects
Search for any object in the catalogue: satellites, old rocket parts and debris. See how high it
is and how fast it is moving, updating every second, and when it will next pass over your town.

### Keep a space journal
Save a pass to watch for, then record what happened together: *"I think I saw it"* or *"We saw it
together"*. Earn badges for exploring, learning and experimenting. Pip, the friendly astronaut
guide, cheers children on and never makes them feel bad about an empty journal.

## Why this matters for the next generation

**Satellites quietly run everyday life.** Maps and directions, weather forecasts, phone calls,
television, internet in remote places, the precise time banks and power grids rely on, help for
farmers and disaster response all depend on machines flying hundreds or thousands of kilometres
overhead. Most adults use them every day without ever thinking about them. Today's children
will grow up depending on them even more.

**Space is a shared place, and it is getting crowded.** Tens of thousands of objects are tracked
in orbit, and many of them are broken satellites, spent rocket stages and fragments from
collisions. Like oceans and the climate, near-Earth space belongs to everyone, and today's children
will decide how it is cared for. The app treats this as a stewardship lesson, not a scary one.

**It builds the habits of a scientist.** The app is honest about what it knows and doesn't know,
and it teaches children to be the same:

- A **prediction is not a sighting**. The app always says which one it is showing.
- A **model is not the real thing**. Every lab is marked "Simplified model, not a real satellite"
  and lists what it leaves out.
- **Time and place matter.** Every time on screen says whether it is now, a prediction or a replay.
- **Facts have sources.** Lessons name where their information comes from, and one lesson, *How our
  app knows*, explains how the app itself works out where satellites are.

**It opens doors.** Orbits bring together physics, maths, geography, engineering, computing and
environmental care. A child who has launched a satellite in the Orbit lab, or watched the space
station cross their own sky, has a real-world reason to love these subjects. Some of them may go on
to build, fly or protect the satellites of the future.

**And it keeps the wonder.** Above all, it invites children to step outside, look up and feel
curious about the sky.

## Made with children and families in mind

- **No account, no ads, no analytics, no chat, no in-app purchases.**
- **Never asks for location.** You choose a town from a list, and it stays on the device.
- **The camera is optional.** It is used only while the sky view is open, and nothing it sees is
  saved or sent.
- **Works offline** with the space data that comes with the app.
- **Built for every child**: large rounded buttons, read-aloud text, a button for every gesture,
  words that work with screen readers, and respect for reduced-motion settings.
- **A parent area** behind an adult check, for settings, downloads and privacy details.

## This repository

| Folder | What it holds |
|---|---|
| [`android-app/`](android-app/) | The Android app (Kotlin, Jetpack Compose) with its orbit, sky and lesson modules, tests, the catalogue ingestion job and the release script. Start with [`android-app/docs/release.md`](android-app/docs/release.md) to build and publish it. |
| [`catalog-server/`](catalog-server/) | One ASP.NET Core MVC app that hosts everything the Android app links to or downloads: the website (landing page, [privacy policy](catalog-server/src/ArkSpaceTrace.CatalogServer/wwwroot/privacy.html), [help](catalog-server/src/ArkSpaceTrace.CatalogServer/wwwroot/support.html) and the one-minute introduction video, in its `wwwroot/`) and the catalogue, fetched from CelesTrak on a polite schedule. See [`catalog-server/README.md`](catalog-server/README.md); the website's pictures and video are made by [`catalog-server/tools/site/`](catalog-server/tools/site/README.md). |

<p align="center">
  <img src="android-app/store/screenshots/phone-1.png" alt="Find real satellites in the sky above your town" width="180">
  <img src="android-app/store/screenshots/phone-2.png" alt="Fly around Earth in 3D and follow the space station" width="180">
  <img src="android-app/store/screenshots/phone-3.png" alt="18 short lessons with pictures and a voice that reads aloud" width="180">
  <img src="android-app/store/screenshots/phone-4.png" alt="Six hands-on labs: launch a satellite and see what happens" width="180">
</p>

---

<p align="center"><sub>Ark Space Trace is being built and tested for Android. It is not yet on Google Play.<br>
Orbit data comes from public satellite catalogues such as CelesTrak. Earth imagery: NASA.</sub></p>
