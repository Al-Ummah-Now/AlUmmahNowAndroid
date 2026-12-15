# Studio "Upload again" (Android), head 1fd4cc2d

Frames from the real Studio shell (`ReuploadReviewShots`, Robolectric, dark), en/ar × phone/tablet:

1. Content list: a failed upload with **Upload again**, another one already going back (42%).
2. The Upload again page: **Look for** the original file name (isolated left to right), the kept size, then the
   Photo Picker ("Choose from videos") or the file browser.
3. A picked file that is not the first one (another name and size): warned about, **Upload anyway** still offered.
4. The upload under way (the same background queue as new uploads).
5. The list after closing the page: the row shows its progress.
6. The editor's banner with Upload again.

The system picker is replaced by a fixed file (`LocalReuploadPicker`), as no picker can open under Robolectric.
