<div align="center">

<img src="fastlane/metadata/android/en-US/images/icon.png" alt="Icon" height="100"/>

# Compass

### A simple and clean compass for Android, with a map

A fork of [Kr0oked/Compass](https://github.com/Kr0oked/Compass) that installs as a
separate app (`com.anshlabs.compass`) and adds an OpenStreetMap based map showing
your current position, with a small live compass overlay.

[<img src="https://i.ibb.co/q0mdc4Z/get-it-on-github.png"
alt="Get it on GitHub"
height="80">](https://github.com/anshlabs716/compass/releases/latest)

</div>

## Features

* Can point to magnetic north as well as true north
* Switches to a sighting compass when held upright, for aiming at distant landmarks
* Shows exact degrees and cardinal direction
* Displays sensor status
* Haptic feedback
* Light and dark theme
* **Map** (new in this fork): OpenStreetMap based map of your surroundings with your
  position marker and a small live compass; location is only used while the map is
  open, and the map works without the location permission too
* No advertisements
* No trackers
* No unnecessary permissions

## Install

Grab the latest signed APK from the
[releases page](https://github.com/anshlabs716/compass/releases).
Requires Android 7.0+ and a magnetic compass sensor.

## Screenshots

<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" alt="Screenshot Light theme" height="500"/>
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" alt="Screenshot Dark theme" height="500"/>
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" alt="Screenshot Sighting mode" height="500"/>

## Credits

Based on [Compass](https://github.com/Kr0oked/Compass) by [Philipp Bobek](https://github.com/Kr0oked).
All compass functionality is upstream's work; this fork only adds the map and changes
the application ID so it can be installed alongside the original.

Map data © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors,
tiles © [CARTO](https://carto.com/attributions).

## License

This project is licensed under the GNU GPL v3.
See the [LICENSE](LICENSE) file for the full license text.
