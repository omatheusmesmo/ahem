# ADR 0006: LinkedIn document PDF built from image slides

- Status: Proposed
- Date: 2026-12-21
- Spike: #155

Number 0005 is taken by pull request #180.

## Context

A carousel that goes to Instagram as image slides and to LinkedIn as a document (#152) needs the same slides uploaded twice. The question of #155: can Ahem build the PDF from the image slides itself, inside the native executable, within a 256 MB heap, without `java.awt` or `javax.imageio` outside the transcoding adapter?

## Options

1. A minimal PDF writer in plain Java. Each page holds one JPEG, copied unchanged as a `DCTDecode` image stream.
2. A PDF library: Apache PDFBox (directly or through `quarkus-pdfbox`) or OpenPDF.
3. Not in Ahem: the owner or the kit tooling produces the PDF.

| | 1. Own writer | 2. Library | 3. Outside Ahem |
|---|---|---|---|
| New dependency | None | PDFBox: `pdfbox`, `fontbox`, `pdfbox-io`, 3,769,489 bytes of jars. OpenPDF: one jar, 2,289,544 bytes | None |
| `java.awt` | None | Referenced by 151 of 766 classes of `pdfbox` and 82 of 521 of `openpdf` | None |
| Memory per slide | A 64 KiB buffer | Both keep the compressed image in memory by default | Not applicable |
| Native image | Plain `java.nio` and `java.io`, not yet built natively | Not tried. PDFBox needs build configuration, OpenPDF has no known recipe | Not applicable |
| Code to own | About 300 lines | Integration and native configuration | None |
| Owner effort | None | None | Every carousel is uploaded twice |

## Evidence

### LinkedIn

The [Documents API](https://learn.microsoft.com/en-us/linkedin/marketing/community-management/shares/documents-api?view=li-lms-2026-11), in the view for version 202611 (the default of `ahem.networks.linkedin.api-version`, page updated 2026-06-24, read 2026-12-21), states: "The file size can't exceed 100MB and 300 pages. The following file types are supported: PPT, PPTX, DOC, DOCX, and PDF." The page states no PDF version, page size, orientation, colour space or font requirement. No document was uploaded to LinkedIn during this spike, so acceptance of the generated file is not verified.

`MediaConstraintPolicy` already limits `LINKEDIN_DOCUMENT` to `application/pdf`, 100 MB and one item. It does not count pages.

### Option 1: measurements

The prototype is `JpegSlidePdfWriter` with `JpegHeader` in `adapter.out.media`. Nothing calls it.

Measured with the compiled classes on a JVM (OpenJDK 27, x86_64, serial collector), not natively, with synthetic slides made by ImageMagick:

| Slides | Sum of inputs | PDF size | Maximum heap | Time, cold JVM | Bytes allocated by the thread |
|---|---|---|---|---|---|
| 10 at 1080 x 1350 | 5,857,826 | 5,862,637 (4,811 more) | 32 MB | 47 ms | 2,179 KiB |
| 10 noise images at 4320 x 5400 | 406,654,928 | 406,659,761 (4,833 more) | 32 MB and 8 MB | 802 ms and 1,166 ms | 2,178 KiB |

The times include class loading and depend on the disk cache, and the machine is not the deployment board.

By design the writer holds one 64 KiB copy buffer, three numbers per slide, one cross reference offset (a `long`) per object (three objects per slide) and short strings. Image data is never held beyond the buffer. The JDK also keeps a temporary direct buffer of the read size per thread.

The second row shows that the output can pass LinkedIn's 100 MB: the caller must check the size.

Rendering of a document with a baseline, a progressive and a greyscale slide:

- `qpdf --check` finds no syntax or stream error.
- `pdfimages -j` extracts files identical byte for byte to the sources.
- Ghostscript renders the first page identical to a libjpeg decode of its source (RMSE 0), and renders all ten pages of the ten slide document with `-dPDFSTOPONERROR`.
- Poppler renders all three pages. Its RMSE against the source is about 2.5%, with channel means within 0.004 on the first page, which comes from its decoder since the bytes are the same.

Acrobat, PDFium, pdf.js, Apple Preview and LinkedIn's viewer were not tried.

### Option 1: what it refuses

| Input | Why |
|---|---|
| 4 components (CMYK, YCCK) | Files with the Adobe marker store inverted values and need `/Decode [1 0 1 0 1 0 1 0]`, others do not, and without an ICC profile `DeviceCMYK` colours depend on the viewer. Slides made for screens are RGB, so the writer refuses instead of guessing |
| EXIF orientation 2 to 8 | Viewers ignore EXIF in an embedded stream, so the slide would be sideways. The page matrix could rotate it later |
| Lossless, hierarchical or arithmetic coding, 12 bit samples, 2 components | Not safe to assume a viewer decodes them |
| Not a JPEG, truncated header, no frame header | Cannot be described |

Known limits:

- An embedded ICC profile (for example Display P3) is ignored, because the image is declared `DeviceRGB` or `DeviceGray`. Colours can look less saturated. Copying the profile into an `ICCBased` colour space needs no decoding and can be added.
- Only the header is read. A file damaged after the frame header is copied as it is and shows as a broken page.
- One page unit is one pixel. Past 14,400 units on the longer side the page is scaled down, which keeps within the Acrobat page size limit (PDF Reference, appendix C; taken as known, not re-read for this spike).
- `MediaProbe` returns width and height only, and stops at the frame header. The writer has its own reader for the frame type, component count and EXIF orientation, so that `MediaProbeResult` does not change for a spike.

### Option 2: libraries

Not built natively, so there are no executable size or resident memory figures. Jar sizes (from Maven Central) are not executable size deltas.

PDFBox 3.0.8:

- `JPEGFactory.createFromStream` reads the whole file into a `byte[]` and reads its dimensions with `javax.imageio`, so it breaks both constraints. The lower level `PDImageXObject` constructor that takes an encoded stream avoids decoding, but `PDDocument` defaults to a memory only stream cache.
- `PDDocument` has a static AWT warm-up. It broke native images without AWT libraries: [PDFBOX-6214](https://issues.apache.org/jira/browse/PDFBOX-6214), fixed in 3.0.8, and [PDFBOX-6219](https://issues.apache.org/jira/browse/PDFBOX-6219), fixed for the unreleased 3.0.9.
- [quarkus-pdfbox](https://github.com/quarkiverse/quarkus-pdfbox) 4.0.0 (built with Quarkus 4.0.0) adds a GraalVM feature, run time initialisation, all charsets, resource directories and reflection entries, and depends on `quarkus-awt` and `pdfbox-tools`. It is not managed by `quarkus-bom` 4.0.2.1.

OpenPDF 4.0.1:

- It writes a JPEG as `DCTDecode` without decoding it, but first copies the whole file into memory. Its BouncyCastle and Brotli dependencies are optional.
- `org.openpdf.text.Image` imports `java.awt` types.
- No native image support statement was found. The one report found for Quarkus, [OpenPDF issue 878](https://github.com/LibrePDF/OpenPDF/issues/878) (2023), failed on AWT and was closed as not planned.

Either library would put `java.awt` outside the transcoding adapter.

## Decision

Proposed: yes, build the document inside Ahem with option 1. It needs no dependency, its memory does not grow with image size, and the job is small and fixed: one image per page, no text, no fonts. A library brings AWT, native configuration and in memory buffering for features that are out of scope.

The prototype stays unused until the follow-up issue is implemented. Before that issue is closed, one generated document has to be accepted by LinkedIn with the owner's account.

## Not measured yet

- Executable size delta and resident memory. The writer is unreachable code, so the native executable built from this spike does not contain it, and the footprint report of the `native` job (`scripts/footprint.sh`, artifact `footprint-report`) cannot show a cost. It will once the follow-up wires it in. That report measures the running stack, not a document being built.
- No `@QuarkusIntegrationTest`: there is no HTTP behaviour to reach. The unit tests run on the JVM only.

## Consequences

- The follow-up is described below. Nothing changes for users now.
- If LinkedIn rejects the output, or slides need text or vector content, this decision is revisited.

## Implementation (#185)

The writer is used through the `SlideDocumentWriter` port when a composition is applied. The statements
above about the prototype being unused describe the spike. What differs from the follow-up below: the
document is built only for a target that names `LINKEDIN_DOCUMENT` (images alone still default to
`LINKEDIN_POST`), and PNG slides are transcoded at full size, up to 14,000,000 pixels each.

## Follow-up issue

Title: `feat: build the LinkedIn document from image slides`

Scope:

- A port in `application.port` implemented by the writer in `adapter.out.media`.
- When composing (#152), a LinkedIn document target with image slides and no PDF gets a generated one. It is built when the composition is applied, not at publish time. The preview stays a pure computation and only says that a document will be built from the slides.
- The PDF is stored as an ordinary content addressed media asset, not as a media variant: a variant belongs to one asset, and the document comes from several. The same slides in the same order give the same bytes, so the existing SHA-256 lookup reuses the asset.
- PNG slides are first turned into JPEG with the existing transcoder. Its Instagram aspect ratio and width rules must not apply to a composition that has no Instagram target.
- A slide the writer refuses, more than 300 slides or a document over 100 MB becomes an `ERROR` finding that names the slide or the limit.

Acceptance criteria:

- Five PNG slides and no PDF, composed for LinkedIn, produce a draft with a five page document that can be opened from the preview before approval.
- Applying twice without changes creates no second asset.
- CMYK, rotated and oversized inputs produce findings and no asset.
- A `@QuarkusTest` with its `@QuarkusIntegrationTest` subclass builds a document from fixture slides and checks its structure in the native executable.
- The PR reports executable size before and after, and resident memory and time while building a document from ten 1080 x 1350 slides.
- One generated document is uploaded and displayed correctly on LinkedIn.
- The LinkedIn section of ADR 0002 is reviewed, and the documentation site describes the behaviour.
