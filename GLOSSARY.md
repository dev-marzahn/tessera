# Tessera

Tessera is an unofficial desktop and Android client for sankakucomplex.com. The language here is the client's, not Sankaku's API.

## Browsing

**Grid**:
The results of one search, shown as a scrolling wall of post previews.
_Avoid_: Feed (that's chosen by Sankaku), results page, gallery

**Post**:
One upload on Sankaku: an image, video or GIF with its tags.
_Avoid_: Image, item

**Viewer**:
A post shown over the grid it was opened from, stepping through that grid's posts.
_Avoid_: Lightbox, post view, detail screen

**Recommended posts**:
Posts Sankaku suggests as similar to one post, shown with that post's details.
_Avoid_: Related posts, similar posts

**Preset**:
A sidebar entry that opens a grid on fixed tags (Popular, Top, Favourites), with nothing carried over from the current search.
_Avoid_: Popular screen, top screen

**Feed**:
Posts Sankaku picks for the account (For you, Following): in the queue, a source that persists. One queue item each (opening one that's open goes to it) that recurs, is never closed, and remembers where you stopped. Posts kept from it sit under it as their source, in its block. Signed in, Following is always in the queue (For you too, if the user turns it on), added at the end when it comes in; after that it's an ordinary item, which nothing keeps last. The feed isn't counted in the count pill, its kept posts are.
_Avoid_: Timeline, stream

**Feed marks**:
What Following remembers of how far it was read, on this device: the newest post reached, and at most one gap, the unread posts between where the user stopped among new posts (the stop mark) and what they had read before. They show as the headings "N new", "You're caught up" and "Continue · N left from last time". A post is reached when it's on screen in the feed's grid.
_Avoid_: Read markers, unread count, bookmark

## The queue

**Queue**:
Everything the user is going through or has kept to come back to, in order, on one device. The only one: there's no separate "Later" list.
_Avoid_: Tab list, Later list, backlog

**Queue item**:
One place in the queue: a source, a kept post or a feed. The tab strip shows queue items as tabs; on a phone the count pill shows where the current one is.
_Avoid_: Tab (that's only how a queue item is drawn), window

**Source**:
A search kept in the queue, gone through in its grid, which keeps its place. An artist is just a tag. Its order, rating and Hide my favourites are settings of the one source, which change it in place. A source ends only when the user closes it.
_Avoid_: Saved search, bookmark, grid tab

**Kept post**:
A post put in the queue to see again, placed after its source: the grid or feed it was kept from. It lasts until it's seen and the user clears viewed posts. One kept from the viewer starts unseen: the showing it was kept from doesn't count (#537). On a phone, long-pressing a post keeps it, and its grid cell says "Kept" (desktop: "In tab").
_Avoid_: Saved post

**Block**:
A source or a feed together with the kept posts that follow it. When the source is closed (or a feed leaves the queue, as on signing out) the kept posts stay as a block marked "from artist_x (closed)", until a source on that search is opened again or its posts are dropped or cleared.
_Avoid_: Group, stack

**Lone post**:
A post shown with no grid behind it, as every post not tapped in a grid is. It is a kept post; opened from a kept post, it joins that post's block, closed or not.
_Avoid_: Post page

**Seen**:
A post the user has opened and acted on, or moved on from once it was fully shown. Scrolling past a post in a grid doesn't make it seen.
_Avoid_: Read, viewed (except in "Clear viewed")

**Queue page**:
The full-screen list of the queue, by blocks, that the app opens on at a start when the queue holds more than the current item (a kept post, or a second source).
_Avoid_: Tab list (the sheet it replaced), queue screen

**Count pill**:
On a phone, the "▤ 2 / 9" pill at the bottom of a grid, or over a post's picture, that says where the current item is in the queue and opens the queue page. In a block it counts the block instead: "▤ Landscape · 3 / 8" on a kept post, "▤ Landscape · 8 kept" on its source (#501). Undo grows out of it after a close, after Clear viewed, and after long-pressing a kept post takes it out of the queue.
_Avoid_: Tab bar, tab pill (the retired ‹ n / N ›)

**Start**:
A cold launch, or coming back after more than 5 minutes away: what "Start on" acts on. It ends whatever was over the queue (the Sort deck, a finds card, the End of the queue card), so the queue page or Browse shows first. Starting on Browse brings the queue's one Browse grid in front, never a second. It never ends a session, and it doesn't bring back the queue page's blur, which lasts only until the queue's first use since the app started (#264).
_Avoid_: Session, launch (when a return counts too)

**Session**:
Everything since the user last chose Clear viewed. Closing the app never ends one.
_Avoid_: Visit, launch

**Faded source** (retired 2026-11-13, #596):
What an earlier version set aside after a source went 3 days untouched (#215), with its Faded section, Last chance and Up next offers. Nothing fades now: a source stays in the queue until it's closed. A faded list still in `tabs.json` comes back as queue items at the next launch.
_Avoid_: Archived, expired

**End of the queue**:
The text-only card past the last queue item, whatever it is (a feed's block too), "You've reached the end", with Back to the start and Browse. Moving on past the last item shows it on every platform. On desktop it stands in like a passing tab: one more move on (Shift+D, Ctrl-Tab) wraps to item 1, and a move back shows the last item again. It is not a queue item: it isn't saved or counted. It is never the first thing shown at a start. Back from a run started on it returns to it.
_Avoid_: Empty state, last page

**Now / later**:
Opening something now (a tap) puts it in front of the current block. Opening it for later (a new tab) puts it right after the current block, after what was opened for later from it before. Opening a queue item from the queue page brings its block to the front.
_Avoid_: Foreground and background (for placement)

**Later (a kept post's state)** (#665):
A kept post swiped on, to come back to at the end of the session: a state of its own, not seen. It survives a relaunch and lasts until the post is dropped or Clear viewed ends the session; Go through later visits the Later posts in queue order. Not the same as opening for later (above), which places a new item.
_Avoid_: Skipped, seen (for a swiped-on kept post), Later list

**Background tab**:
A tab opened without leaving the current one. It's how a kept post or a source opened for later is held, until the queue replaces tabs.
_Avoid_: "Open later"

**Post tab**:
A tab whose current screen is a single post: a lone post, held as a tab.
_Avoid_: Post page
