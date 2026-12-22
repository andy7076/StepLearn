package cn.step.learn;

/** Release routes are built in. The manifest never supplies an arbitrary download URL. */
final class UpdateSources {
    private static final String REPO = "andy7076/StepLearn";
    private static final String PAGES = "https://andy7076.github.io/StepLearn/";
    private static final String RAW = "https://raw.githubusercontent.com/" + REPO + "/main/docs/";
    private static final String CDN = "https://cdn.jsdelivr.net/gh/" + REPO + "@main/docs/";
    private static final String RELEASES = "https://github.com/" + REPO + "/releases/";

    static String home() { return PAGES; }
    static String[] packs(String file) {
        return new String[]{PAGES+"packs/"+file, CDN+"packs/"+file, RAW+"packs/"+file};
    }
    static String[] manifests() {
        return new String[] { PAGES + "update.json", CDN + "update.json", RAW + "update.json",
                RELEASES + "latest/download/update.json" };
    }
    static String[] downloads(String file) {
        String version = file.substring("StepLearn-".length(),file.length()-4);
        return new String[] { PAGES + "downloads/" + file, CDN + "downloads/" + file,
                RELEASES + "download/v" + version + "/" + file, RAW + "downloads/" + file };
    }
}
