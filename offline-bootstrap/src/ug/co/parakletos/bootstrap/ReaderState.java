package ug.co.parakletos.bootstrap;

public final class ReaderState {
    public static final String LIBRARY = "library";
    public static final String STUDY = "study";

    private ReaderState() {}

    public static String restore(String route) {
        return STUDY.equals(route) ? STUDY : LIBRARY;
    }

    public static boolean canStudy() {
        return false;
    }
}