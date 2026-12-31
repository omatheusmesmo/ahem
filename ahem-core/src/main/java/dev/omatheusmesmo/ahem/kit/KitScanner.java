package dev.omatheusmesmo.ahem.kit;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class KitScanner {

    private static final Pattern NETWORK_FOLDER = Pattern.compile("^(\\d+)-(.+)$");
    private static final Pattern NUMBERED_FILE = Pattern.compile("^(\\d+)-(.+)$");
    private static final Pattern SLIDE_FILE = Pattern.compile("^slide-(\\d+)\\.(png|jpe?g)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern IMAGE_FILE = Pattern.compile("(?i)image\\.(png|jpe?g)");
    private static final Pattern POST_IMAGE_FILE = Pattern.compile("(?i)image(-(\\d{1,4}))?\\.(png|jpe?g)");
    private static final Pattern FILE_NUMBER = Pattern.compile("(\\d{1,4})\\.[^.]+$");
    private static final Pattern POST_ALT_FILE = Pattern.compile("(?i)alt(-\\d{1,4})?\\.txt");

    private KitScanner() {
    }

    public static KitScanResult scan(Path seriesRoot) throws IOException {
        return scan(seriesRoot, null);
    }

    public static KitScanResult scan(Path seriesRoot, KitManifest manifest) throws IOException {
        if (!Files.isDirectory(seriesRoot)) {
            throw new IOException("Kit root is not a directory: " + seriesRoot);
        }
        List<KitProblem> problems = new ArrayList<>();
        String defaultSlug = seriesRoot.getFileName().toString();
        KitSeriesDescriptor series = seriesFromManifest(manifest, defaultSlug);

        List<Path> postDirs = new ArrayList<>();
        try (var children = KitFiles.sortedChildren(seriesRoot)) {
            children.filter(Files::isDirectory)
                    .filter(path -> !"_src".equals(path.getFileName().toString()))
                    .forEach(postDirs::add);
        }

        List<KitPostDescriptor> posts = new ArrayList<>();
        int ordinal = 1;
        for (Path postDir : postDirs) {
            String folder = postDir.getFileName().toString();
            Optional<KitManifest.KitManifestPost> manifestPost = manifestPost(manifest, folder);
            int postOrdinal = ordinal;
            LocalDate planned = manifestPost.map(KitManifest.KitManifestPost::date).orElse(null);
            Boolean postAi = manifestPost.map(KitManifest.KitManifestPost::aiGenerated).orElse(null);
            String title = humanize(folder);
            KitManifest.KitManifestComposition composed = manifestPost
                    .map(KitManifest.KitManifestPost::composition)
                    .orElse(null);
            boolean networkFolders = hasNetworkFolders(postDir);
            if (composed != null && networkFolders) {
                problems.add(new KitProblem(
                        KitProblemKind.INVALID_LAYOUT,
                        KitFiles.relativePath(seriesRoot, postDir),
                        "A post has network folders or a composition, not both: the composition is ignored"));
            }
            KitCompositionDescriptor composition = composed == null || networkFolders ? null
                    : KitCompositionScanner.scan(seriesRoot, postDir, composed, problems).orElse(null);
            List<KitPublicationDescriptor> publications = composed != null && !networkFolders ? List.of()
                    : scanPublications(seriesRoot, postDir, manifestPost.orElse(null), problems);
            posts.add(new KitPostDescriptor(folder, postOrdinal, slugFromFolder(folder), title, planned, postAi,
                    publications, composition));
            ordinal++;
        }

        List<KitAccountBinding> accounts = accountBindings(manifest);
        return new KitScanResult(new KitDescriptor(series, posts, accounts), List.copyOf(problems));
    }

    /** Whether every composition of the manifest is in the scan: one with a problem is left out of it. */
    public static boolean compositionsRead(KitManifest manifest, KitScanResult result) {
        if (manifest == null || manifest.posts() == null) {
            return true;
        }
        return manifest.posts().stream()
                .filter(post -> post.composition() != null)
                .allMatch(post -> result.descriptor().posts().stream()
                        .anyMatch(scanned -> scanned.kitFolder().equals(post.folder())
                                && scanned.composition() != null));
    }

    private static boolean hasNetworkFolders(Path postDir) throws IOException {
        try (var children = KitFiles.sortedChildren(postDir)) {
            return children.filter(Files::isDirectory)
                    .anyMatch(child -> NETWORK_FOLDER.matcher(child.getFileName().toString()).matches());
        }
    }

    private static KitSeriesDescriptor seriesFromManifest(KitManifest manifest, String defaultSlug) {
        if (manifest == null || manifest.series() == null) {
            return new KitSeriesDescriptor(defaultSlug, humanize(defaultSlug), "America/Sao_Paulo", null);
        }
        KitManifest.KitManifestSeries raw = manifest.series();
        String slug = raw.slug() != null && !raw.slug().isBlank() ? raw.slug() : defaultSlug;
        String title = raw.title() != null && !raw.title().isBlank() ? raw.title() : humanize(slug);
        String zone = raw.timezone() != null && !raw.timezone().isBlank() ? raw.timezone() : "America/Sao_Paulo";
        return new KitSeriesDescriptor(slug, title, zone, raw.aiGenerated());
    }

    private static List<KitAccountBinding> accountBindings(KitManifest manifest) {
        if (manifest == null || manifest.accounts() == null) {
            return List.of();
        }
        List<KitAccountBinding> bindings = new ArrayList<>();
        manifest.accounts().forEach((network, handle) -> bindings.add(new KitAccountBinding(network, handle)));
        return List.copyOf(bindings);
    }

    private static Optional<KitManifest.KitManifestPost> manifestPost(KitManifest manifest, String folder) {
        if (manifest == null || manifest.posts() == null) {
            return Optional.empty();
        }
        return manifest.posts().stream().filter(post -> folder.equals(post.folder())).findFirst();
    }

    private static List<KitPublicationDescriptor> scanPublications(
            Path seriesRoot,
            Path postDir,
            KitManifest.KitManifestPost manifestPost,
            List<KitProblem> problems) throws IOException {
        List<KitPublicationDescriptor> publications = new ArrayList<>();
        List<Path> networkDirs = new ArrayList<>();
        try (var children = KitFiles.sortedChildren(postDir)) {
            children.filter(Files::isDirectory).forEach(networkDirs::add);
        }
        for (Path networkDir : networkDirs) {
            String folderName = networkDir.getFileName().toString();
            Matcher matcher = NETWORK_FOLDER.matcher(folderName);
            if (!matcher.matches()) {
                problems.add(new KitProblem(
                        KitProblemKind.UNKNOWN_FOLDER,
                        KitFiles.relativePath(seriesRoot, networkDir),
                        "Network folder name must match <order>-<kind>"));
                continue;
            }
            int order = Integer.parseInt(matcher.group(1));
            String suffix = matcher.group(2);
            Optional<KitFolderKind> kind = KitFolderKind.fromSuffix(suffix);
            if (kind.isEmpty()) {
                problems.add(new KitProblem(
                        KitProblemKind.UNKNOWN_FOLDER,
                        KitFiles.relativePath(seriesRoot, networkDir),
                        "Unknown network folder suffix: " + suffix));
                continue;
            }
            Optional<KitManifest.KitManifestPublication> declared = manifestPublication(manifestPost, folderName);
            LocalTime scheduled = declared.map(KitManifest.KitManifestPublication::at).orElse(null);
            Boolean pubAi = declared.map(KitManifest.KitManifestPublication::aiGenerated).orElse(null);
            Boolean madeForKids = declared.map(KitManifest.KitManifestPublication::madeForKids).orElse(null);
            if (madeForKids != null && !kind.get().format().youTube()) {
                problems.add(new KitProblem(
                        KitProblemKind.INVALID_LAYOUT,
                        KitFiles.relativePath(seriesRoot, networkDir),
                        "madeForKids is only for YouTube publications: it is ignored"));
                madeForKids = null;
            }
            Optional<List<KitItemDescriptor>> items = parsePublication(
                    seriesRoot,
                    networkDir,
                    kind.get(),
                    problems);
            if (items.isEmpty()) {
                continue;
            }
            publications.add(new KitPublicationDescriptor(
                    folderName,
                    order,
                    kind.get().format(),
                    scheduled,
                    pubAi,
                    madeForKids,
                    items.get()));
        }
        publications.sort(Comparator.comparingInt(KitPublicationDescriptor::folderOrder));
        return publications;
    }

    private static Optional<KitManifest.KitManifestPublication> manifestPublication(
            KitManifest.KitManifestPost manifestPost,
            String folderName) {
        if (manifestPost == null || manifestPost.publications() == null) {
            return Optional.empty();
        }
        return manifestPost.publications().stream().filter(pub -> folderName.equals(pub.folder())).findFirst();
    }

    private static Optional<List<KitItemDescriptor>> parsePublication(
            Path seriesRoot,
            Path networkDir,
            KitFolderKind kind,
            List<KitProblem> problems) throws IOException {
        return switch (kind) {
            case LINKEDIN_CAROUSEL -> parseLinkedInCarousel(seriesRoot, networkDir, problems);
            case LINKEDIN_VIDEO -> parseSingleTextVideo(seriesRoot, networkDir, "post.txt", "video.mp4", problems);
            case LINKEDIN_POST -> parseLinkedInPost(seriesRoot, networkDir, problems);
            case INSTAGRAM_CAROUSEL -> parseInstagramCarousel(seriesRoot, networkDir, problems);
            case INSTAGRAM_REEL -> parseSingleTextVideo(seriesRoot, networkDir, "caption.txt", "reel.mp4", problems);
            case INSTAGRAM_IMAGE -> parseInstagramImage(seriesRoot, networkDir, problems);
            case YOUTUBE_SHORT -> parseYoutube(seriesRoot, networkDir, "short.mp4", true, problems);
            case YOUTUBE -> parseYoutube(seriesRoot, networkDir, "video.mp4", false, problems);
            case X_THREAD -> parseXThread(seriesRoot, networkDir, problems);
            case X_POST -> parseXPost(seriesRoot, networkDir, problems);
        };
    }

    private static Optional<List<KitItemDescriptor>> parseLinkedInCarousel(
            Path seriesRoot,
            Path dir,
            List<KitProblem> problems) throws IOException {
        Path postTxt = dir.resolve("post.txt");
        Path pdf = dir.resolve("carousel.pdf");
        Path titleTxt = dir.resolve("document-title.txt");
        if (missing(seriesRoot, postTxt, pdf, titleTxt, problems)) {
            return Optional.empty();
        }
        String title = KitFiles.readText(titleTxt);
        String text = KitFiles.readText(postTxt);
        KitMediaRef media = KitFiles.mediaRef(seriesRoot, pdf);
        var item = new KitItemDescriptor(0, title, text, List.of(media));
        return Optional.of(List.of(item));
    }

    private static Optional<List<KitItemDescriptor>> parseLinkedInPost(
            Path seriesRoot,
            Path dir,
            List<KitProblem> problems) throws IOException {
        Path postTxt = dir.resolve("post.txt");
        if (!Files.exists(postTxt)) {
            problems.add(missingFile(seriesRoot, postTxt));
            return Optional.empty();
        }
        List<Path> files = regularFiles(dir);
        Optional<Map<Integer, Path>> images = postImages(seriesRoot, dir, files, problems);
        if (images.isEmpty()) {
            return Optional.empty();
        }
        Set<String> altFiles = new HashSet<>();
        List<KitMediaRef> media = new ArrayList<>();
        for (var image : images.get().entrySet()) {
            String altName = image.getKey() == 0 ? "alt.txt" : "alt-" + altNumber(image.getValue()) + ".txt";
            Path altTxt = dir.resolve(altName);
            KitMediaRef ref = KitFiles.mediaRef(seriesRoot, image.getValue());
            if (Files.exists(altTxt)) {
                altFiles.add(altName);
                ref = ref.withAltText(KitFiles.readText(altTxt));
            }
            media.add(ref);
        }
        for (Path file : files) {
            String name = file.getFileName().toString();
            if (POST_ALT_FILE.matcher(name).matches() && !altFiles.contains(name)) {
                return invalidLayout(seriesRoot, file,
                        "An alt text file needs the image with the same number: alt-2.txt for image-2", problems);
            }
        }
        return Optional.of(List.of(new KitItemDescriptor(0, null, KitFiles.readText(postTxt), media)));
    }

    private static List<Path> regularFiles(Path dir) throws IOException {
        try (var entries = Files.list(dir)) {
            return entries.filter(Files::isRegularFile).sorted().toList();
        }
    }

    private static Optional<Map<Integer, Path>> postImages(
            Path seriesRoot,
            Path dir,
            List<Path> files,
            List<KitProblem> problems) {
        Map<Integer, Path> images = new TreeMap<>();
        for (Path file : files) {
            Matcher matcher = POST_IMAGE_FILE.matcher(file.getFileName().toString());
            if (!matcher.matches()) {
                continue;
            }
            int number = matcher.group(2) == null ? 0 : Integer.parseInt(matcher.group(2));
            if (images.put(number, file) != null) {
                problems.add(new KitProblem(KitProblemKind.INVALID_LAYOUT, KitFiles.relativePath(seriesRoot, file),
                        "Two images share one number"));
                return Optional.empty();
            }
        }
        if (images.containsKey(0) && images.size() > 1) {
            problems.add(new KitProblem(KitProblemKind.INVALID_LAYOUT, KitFiles.relativePath(seriesRoot, dir),
                    "Use either one image.png, image.jpg or image.jpeg, or numbered image-N files"));
            return Optional.empty();
        }
        return Optional.of(images);
    }

    private static String altNumber(Path image) {
        Matcher matcher = POST_IMAGE_FILE.matcher(image.getFileName().toString());
        return matcher.matches() ? matcher.group(2) : "";
    }

    private static Optional<List<KitItemDescriptor>> invalidLayout(
            Path seriesRoot,
            Path path,
            String message,
            List<KitProblem> problems) {
        problems.add(new KitProblem(KitProblemKind.INVALID_LAYOUT, KitFiles.relativePath(seriesRoot, path), message));
        return Optional.empty();
    }

    private static Optional<List<KitItemDescriptor>> parseSingleTextVideo(
            Path seriesRoot,
            Path dir,
            String textFile,
            String videoFile,
            List<KitProblem> problems) throws IOException {
        Path textPath = dir.resolve(textFile);
        Path videoPath = dir.resolve(videoFile);
        if (missing(seriesRoot, textPath, videoPath, problems)) {
            return Optional.empty();
        }
        String text = KitFiles.readText(textPath);
        KitMediaRef media = KitFiles.mediaRef(seriesRoot, videoPath);
        return Optional.of(List.of(new KitItemDescriptor(0, null, text, List.of(media))));
    }

    private static Optional<List<KitItemDescriptor>> parseInstagramCarousel(
            Path seriesRoot,
            Path dir,
            List<KitProblem> problems) throws IOException {
        Path caption = dir.resolve("caption.txt");
        if (!Files.exists(caption)) {
            problems.add(missingFile(seriesRoot, caption));
            return Optional.empty();
        }
        List<Path> slides = new ArrayList<>();
        try (var files = Files.list(dir)) {
            files.filter(Files::isRegularFile)
                    .filter(path -> SLIDE_FILE.matcher(path.getFileName().toString()).matches())
                    .sorted(Comparator.comparingInt(KitScanner::slideOrder))
                    .forEach(slides::add);
        }
        if (slides.isEmpty()) {
            problems.add(new KitProblem(
                    KitProblemKind.MISSING_FILE,
                    KitFiles.relativePath(seriesRoot, dir),
                    "INSTAGRAM_CAROUSEL needs slide-NN images"));
            return Optional.empty();
        }
        for (int i = 0; i < slides.size(); i++) {
            int expected = i + 1;
            if (slideOrder(slides.get(i)) != expected) {
                problems.add(new KitProblem(
                        KitProblemKind.INVALID_LAYOUT,
                        KitFiles.relativePath(seriesRoot, slides.get(i)),
                        "Carousel slides must be numbered contiguously from slide-01"));
                return Optional.empty();
            }
        }
        String text = KitFiles.readText(caption);
        List<KitMediaRef> media = new ArrayList<>();
        for (Path slide : slides) {
            media.add(KitFiles.mediaRef(seriesRoot, slide));
        }
        return Optional.of(List.of(new KitItemDescriptor(0, null, text, media)));
    }

    private static Optional<List<KitItemDescriptor>> parseInstagramImage(
            Path seriesRoot,
            Path dir,
            List<KitProblem> problems) throws IOException {
        Path caption = dir.resolve("caption.txt");
        if (!Files.exists(caption)) {
            problems.add(missingFile(seriesRoot, caption));
            return Optional.empty();
        }
        List<Path> images;
        try (var files = Files.list(dir)) {
            images = files.filter(Files::isRegularFile)
                    .filter(path -> IMAGE_FILE.matcher(path.getFileName().toString()).matches())
                    .sorted()
                    .toList();
        }
        if (images.size() != 1) {
            problems.add(new KitProblem(
                    images.isEmpty() ? KitProblemKind.MISSING_FILE : KitProblemKind.INVALID_LAYOUT,
                    KitFiles.relativePath(seriesRoot, dir),
                    "INSTAGRAM_IMAGE needs exactly one image.png, image.jpg or image.jpeg"));
            return Optional.empty();
        }
        Path altTxt = dir.resolve("alt.txt");
        String altText = Files.exists(altTxt) ? KitFiles.readText(altTxt) : null;
        return Optional.of(List.of(new KitItemDescriptor(0, null, KitFiles.readText(caption),
                List.of(KitFiles.mediaRef(seriesRoot, images.getFirst())), altText)));
    }

    private static Optional<List<KitItemDescriptor>> parseYoutube(
            Path seriesRoot,
            Path dir,
            String videoName,
            boolean shortForm,
            List<KitProblem> problems) throws IOException {
        Path titleTxt = dir.resolve("title.txt");
        Path descriptionTxt = dir.resolve("description.txt");
        Path video = dir.resolve(videoName);
        if (missing(seriesRoot, titleTxt, descriptionTxt, video, problems)) {
            return Optional.empty();
        }
        String title = KitFiles.readText(titleTxt);
        String text = KitFiles.readText(descriptionTxt);
        List<KitMediaRef> media = new ArrayList<>();
        media.add(KitFiles.mediaRef(seriesRoot, video));
        if (!shortForm) {
            try (var files = Files.list(dir)) {
                files.filter(Files::isRegularFile)
                        .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).startsWith("thumbnail."))
                        .findFirst()
                        .ifPresent(thumb -> {
                            try {
                                media.add(KitFiles.mediaRef(seriesRoot, thumb));
                            } catch (IOException failure) {
                                problems.add(new KitProblem(
                                        KitProblemKind.PARSE_ERROR,
                                        KitFiles.relativePath(seriesRoot, thumb),
                                        failure.getMessage()));
                            }
                        });
            }
        }
        return Optional.of(List.of(new KitItemDescriptor(0, title, text, List.copyOf(media))));
    }

    private static Optional<List<KitItemDescriptor>> parseXThread(
            Path seriesRoot,
            Path dir,
            List<KitProblem> problems) throws IOException {
        Map<Integer, List<Path>> groups = new HashMap<>();
        for (Path file : regularFiles(dir)) {
            Matcher matcher = NUMBERED_FILE.matcher(file.getFileName().toString());
            if (matcher.matches()) {
                int position = Integer.parseInt(matcher.group(1)) - 1;
                groups.computeIfAbsent(position, ignored -> new ArrayList<>()).add(file);
            }
        }
        if (groups.isEmpty()) {
            problems.add(new KitProblem(
                    KitProblemKind.MISSING_FILE,
                    KitFiles.relativePath(seriesRoot, dir),
                    "X thread needs numbered items such as 1-post.txt"));
            return Optional.empty();
        }
        List<Integer> positions = groups.keySet().stream().sorted().toList();
        for (int i = 0; i < positions.size(); i++) {
            if (positions.get(i) != i) {
                problems.add(new KitProblem(
                        KitProblemKind.INVALID_LAYOUT,
                        KitFiles.relativePath(seriesRoot, dir),
                        "X thread numbering must be contiguous starting at 1"));
                return Optional.empty();
            }
        }
        List<KitItemDescriptor> items = new ArrayList<>();
        for (int position : positions) {
            List<Path> files = groups.get(position);
            files.sort(Comparator.comparingInt(KitScanner::fileNumber));
            Path textFile = files.stream()
                    .filter(path -> path.getFileName().toString().endsWith(".txt"))
                    .findFirst()
                    .orElse(null);
            if (textFile == null) {
                problems.add(new KitProblem(
                        KitProblemKind.MISSING_FILE,
                        KitFiles.relativePath(seriesRoot, dir),
                        "X item " + (position + 1) + " needs a .txt file"));
                return Optional.empty();
            }
            String text = KitFiles.readText(textFile);
            List<KitMediaRef> media = new ArrayList<>();
            for (Path file : files) {
                if (file.equals(textFile)) {
                    continue;
                }
                media.add(KitFiles.mediaRef(seriesRoot, file));
            }
            items.add(new KitItemDescriptor(position, null, text, media));
        }
        return Optional.of(items);
    }

    private static Optional<List<KitItemDescriptor>> parseXPost(
            Path seriesRoot,
            Path dir,
            List<KitProblem> problems) throws IOException {
        Path postTxt = dir.resolve("post.txt");
        Path replyTxt = dir.resolve("reply.txt");
        if (!Files.exists(postTxt)) {
            problems.add(missingFile(seriesRoot, postTxt));
            return Optional.empty();
        }
        String postText = KitFiles.readText(postTxt);
        List<Path> files = regularFiles(dir);
        Optional<Map<Integer, Path>> images = postImages(seriesRoot, dir, files, problems);
        if (images.isEmpty()) {
            return Optional.empty();
        }
        List<KitMediaRef> postMedia = new ArrayList<>();
        for (Path image : images.get().values()) {
            postMedia.add(KitFiles.mediaRef(seriesRoot, image));
        }
        for (Path file : files) {
            if (!file.equals(postTxt) && !file.equals(replyTxt) && !images.get().containsValue(file)) {
                problems.add(new KitProblem(KitProblemKind.INVALID_LAYOUT, KitFiles.relativePath(seriesRoot, file),
                        "This file is not used: an x-post takes post.txt, reply.txt and image.png or image-N files"));
            }
        }
        List<KitItemDescriptor> items = new ArrayList<>();
        items.add(new KitItemDescriptor(0, null, postText, postMedia));
        if (Files.exists(replyTxt)) {
            items.add(new KitItemDescriptor(1, null, KitFiles.readText(replyTxt), List.of()));
        }
        return Optional.of(items);
    }

    private static boolean missing(Path seriesRoot, Path... paths) {
        for (Path path : paths) {
            if (!Files.exists(path)) {
                return true;
            }
        }
        return false;
    }

    private static boolean missing(Path seriesRoot, Path a, Path b, List<KitProblem> problems) {
        boolean ok = true;
        if (!Files.exists(a)) {
            problems.add(missingFile(seriesRoot, a));
            ok = false;
        }
        if (!Files.exists(b)) {
            problems.add(missingFile(seriesRoot, b));
            ok = false;
        }
        return !ok;
    }

    private static boolean missing(Path seriesRoot, Path a, Path b, Path c, List<KitProblem> problems) {
        boolean missingAny = false;
        if (!Files.exists(a)) {
            problems.add(missingFile(seriesRoot, a));
            missingAny = true;
        }
        if (!Files.exists(b)) {
            problems.add(missingFile(seriesRoot, b));
            missingAny = true;
        }
        if (!Files.exists(c)) {
            problems.add(missingFile(seriesRoot, c));
            missingAny = true;
        }
        return missingAny;
    }

    private static KitProblem missingFile(Path seriesRoot, Path file) {
        return new KitProblem(
                KitProblemKind.MISSING_FILE,
                KitFiles.relativePath(seriesRoot, file),
                "Required file is missing");
    }

    /** The number right before the extension, so that {@code 1-image-2.png} comes before {@code 1-image-10.png}. */
    private static int fileNumber(Path file) {
        Matcher matcher = FILE_NUMBER.matcher(file.getFileName().toString());
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : 0;
    }

    private static int slideOrder(Path slide) {
        Matcher matcher = SLIDE_FILE.matcher(slide.getFileName().toString());
        return matcher.matches() ? Integer.parseInt(matcher.group(1)) : Integer.MAX_VALUE;
    }

    private static String slugFromFolder(String folder) {
        return folder.strip().toLowerCase(Locale.ROOT).replace(' ', '-');
    }

    private static String humanize(String value) {
        String cleaned = value.replace('-', ' ').replace('_', ' ');
        return cleaned.substring(0, 1).toUpperCase(Locale.ROOT) + cleaned.substring(1);
    }
}
