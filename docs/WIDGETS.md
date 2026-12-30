# Home screen widgets

Four widgets, drawn by Android with the app closed. All resize both ways from one row (110 x 40 dp) up. They follow light and dark, large text and a screen reader. No new permission, no timer.

| Widget | Shows | Press | Hidden until asked |
| --- | --- | --- | --- |
| Camera | Whether the timer is on | Opens the camera, the camera with a 3 or 10 second timer, or the photo picker | |
| Last project | When it was last saved and how many steps it has | Opens that project. Show picture and Hide picture change only this widget | The picture |
| Lenses | What each lens is set to in the last project | Opens that project with that lens in hand | |
| Projects | How many, their size, the latest six by date | Opens that project, or the list | |

A widget never takes a photo. The two timer buttons set the same timer as the one on the camera screen, and it stays set.

## Why four

The app stores projects and a few settings. These four say all of it that is worth a glance. A photo just taken belongs to the gallery until it is opened as a project, so no widget speaks of it.

## Where it comes from

- `core/Glance.kt` makes a short summary from the project list. `AppModel.refresh` hands it over whenever the list is read: after a save, an import, a delete, a new preview. `widgets/Home.kt` writes it to private storage that is never backed up, and redraws only when something in it differs.
- With no summary yet, a widget reads the projects themselves. So it never says "None yet" when there are some.
- The timer is read from the settings. Changing it redraws the Camera widget.
- A press carries a word from a fixed list (`Way` in `core/Glance.kt`). Anything else is ignored. A press while a picture is being exported only brings the app forward.
- `widget-kit/` is a copy from Shared-Libraries-asoc. Change it there.

## Privacy

- A photo can show anyone, so Last project shows shut blades until Show picture is pressed. Then it also shows the picture of the next project, until Hide picture is pressed.
- Under two rows tall there is no room for a button. A picture that was shown stays shown there: make the widget taller to hide it.
- That choice belongs to one widget on one phone. It is not carried over to a new phone.
- Dates, counts and lens names are always shown. The widgets are for the home screen only.

## States

First run and no projects: "None yet", with Import. A preview that is missing or can't be read: no picture and no button. Projects that can't be read: "Open the app". The camera's own permission is asked for on the camera screen, never by a widget. Dates are written out ("30 Dec", never "today") so they stay true overnight.

## Checked, and not

`core` unit tests cover the summary, the hidden and shown states, the lens words and the list of presses. Pictures at every size come from Shared-Libraries-asoc's `widget-bench`, on an emulator with drawn pictures.

Still to see on a phone: every press, above all Import from a closed app; Show and Hide; the redraw after an edit; how the maker's launcher sizes them.
