# A photo for each person (#128)

## Why

People are shown as initials on a colour. A photo makes a person's page feel like theirs and is quicker to spot in a list. The profile header was laid out with this in mind (#129).

## Goals

- Each person can have one photo, cropped to a round face when it is picked.
- It shows wherever the initials show now: the person's page, the people list, Today's cards and an entry's People card.
- On the person's page (owner, 2026-12-24): **a tap opens the photo large; pressing and holding offers View, Replace and Remove.**
- It is encrypted like entry photos, included in backups, and never logged.
- Backups made before this still import.

## Non-goals

- More than one photo per person, or a gallery on the person's page.
- Picking from photos already in entries: it needs a photo browser the app doesn't have. It can come later without changing any of this.
- Changing the format or size of entry photos.
- Finding faces automatically, or reading contacts.

## Anti-goals (a failure even if it works)

- **A person's photo deleted by the clean-up of unused photo files.**
- An older backup refused, or an import that loses people's photos without saying so.
- A photo saved with its location or other metadata.
- A crop that comes out turned, or not what the circle showed.

## Approaches to the crop

1. **Our own crop screen (chosen).** Move and zoom under a round window, then Save. It reuses the photo viewer's zoom and its limits. No new dependency.
2. **Crop to the middle automatically.** Least work, but anyone off-centre is cut off with no way to fix it.
3. **A crop library.** More features than we need, its own look, and one more thing to keep up to date and check for network access.

## The design

### Using it

| On the person's page | No photo | With a photo |
|---|---|---|
| Tap the face | opens the gallery picker | opens the photo large, with pinch zoom |
| Press and hold | the same | a menu: View photo, Replace photo, Remove photo |
| ⋮ menu | Add photo | Replace photo, Remove photo |

- The ⋮ entries are there because a long press is easy never to find. TalkBack also gets the face's actions by name.
- Remove asks first ("Remove Sam's photo?"), then the initials return.
- In every other place the face is part of its row, as now: a tap does what the row does.
- Where the platform has no photo picker, a face without a photo does nothing when tapped.

### The crop screen

- After a pick: the photo with a round window, the rest dimmed. Drag to move, pinch to zoom, up to 5×. The photo always fills the window. **Save** is pinned at the bottom. Back leaves without saving anything.
- TalkBack: zoom and move are also offered as actions, and the photo can be saved as it first appears (the middle).
- A rotation keeps the crop. If Android closes the app meanwhile, the pick is dropped and the person is unchanged.
- A photo that can't be read says so, in the words entry photos use.

### Storage

- **A new table `person_photos`**: `person_id` (primary key, deleted with the person), `file_name` (unique), `width`, `height`. A table rather than a column on `people`, so saving a name can never overwrite a photo, and entry photos' shape is matched.
- Database version 3: `MIGRATION_2_3` creates the table and changes nothing else.
- **What is kept:** a square of at most 1024 × 1024 px, plus the 256 px thumbnail lists use. The original stays in the gallery. Re-cropping later means picking again.
- `PhotoStore.add` takes an optional crop, as fractions of the upright photo. It is applied after the photo is turned upright and before it is shrunk. The photo is decoded large enough for the cropped part, up to 24 megapixels in memory, so a zoomed-in crop stays sharp without running a phone out of memory.
- **Replace** writes the new file, switches the row in one transaction, then deletes the old file. **Remove**, and deleting a person, delete the file once the row is gone.

### Clean-up

One query already answers "which photo files are in use?" (`PhotoDao.allFileNames`), and deleting, the sweep, import and start-up recovery all ask it. It gains the people's photos, so all of them learn at once. Its name and comment say it covers both.

### Backups

- `BACKUP_FORMAT_VERSION` becomes 2: a new required list, `personPhotos`. The images sit beside entry photos in `photos/`.
- **Version 1 files still import:** they are read as having no people's photos. Every other check on them is unchanged.
- An older Lattice refuses a version 2 file with its existing message asking to update.
- The checks entry photos get apply here too: valid names, no name used twice (across both lists), every listed image present.
- "N photos couldn't be included" and "your N photos will be removed" count people's photos too.
- **A backup with entry photos but none of people** (every version 1 file) gets its own warning before "Replace everything?" when people have photos now: "This backup has no photos of people: N will be removed." Today's warning shows only when a file has no photos at all, so this loss would have gone unsaid (found while planning, 2026-12-24).
- **The reverse too** (found in review, 2026-12-24): a file with people's photos but none from entries, when entries have some now: "This backup has no photos from entries: N will be removed."

### Showing it (core/ui)

- `PersonFace(name, personId, size)` replaces `InitialsFace` in all five places. It shows the photo when there is one, and the initials otherwise, while loading, or if the photo can't be opened.
- The photos come from one map, provided to the whole app as `LocalPersonPhotos`, so no screen's own data has to change.
- The photo picker and the zoomable photo move from the journal feature to core/ui, because people needs them now.

## The photo format (asked 2026-12-24)

Photos are already stored as compressed binary (JPEG, quality 85), and encryption can't make them smaller. A person's photo at this size is small enough that the format doesn't matter. For **entry photos**, WebP would typically save about a quarter to a third at the same quality. Only new photos could use it: converting old ones loses quality and saves little. It would also touch the backup format, so it's a separate decision, worth it only if storage becomes a problem.

## Tests

- `MigrationTest`: a version 2 journal opens as version 3 with everything intact.
- **A sweep, an entry deletion and an import each leave people's photos alone.**
- Replace and Remove delete the old file and nothing else; so does deleting a person.
- A backup round trip keeps the photos; a version 1 file imports; a version 2 file with a missing image or a repeated name is refused.
- The crop: a marked test image, in each of the eight EXIF orientations, comes out as the circle showed it, with no metadata.
- `PersonFace`: photo, no photo, and a photo that fails to open.
- The person's page: tap, press and hold, the ⋮ menu, and the TalkBack actions, with and without a photo.
- On the S10: pick, crop, replace, remove, a restart, an export and import, and a rotated camera photo.

## Size

Two PRs: first storage, clean-up and backups (about 25 files), then the crop screen and the faces (about 25). It starts after #183 and #132. Database version 3 is one-way, so the release that carries it raises `versionCode`.

## My calls (please check)

- **1024 px square is kept, not the original.** Sharp full screen, small in backups.
- **The options are also in the ⋮ menu.**
- **View photo is in the press-and-hold menu too,** so everything is in one place.
- **Archived people keep their photo.**

## Left to the builder

- The exact dimming and handles of the crop screen, and its TalkBack step sizes.
