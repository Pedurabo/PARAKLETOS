import ug.co.parakletos.bootstrap.ReaderState;

public final class ReaderStateTest {

    private static int passed = 0;

    private static void verify(boolean condition, String name) {
        if (!condition) {
            throw new AssertionError(name);
        }

        passed++;
        System.out.println("PASS: " + name);
    }

    public static void main(String[] args) {
        verify(ReaderState.LIBRARY.equals(
            ReaderState.restore(null)), "Initial route");

        verify(ReaderState.LIBRARY.equals(
            ReaderState.restore("library")), "Restore library");

        verify(ReaderState.STUDY.equals(
            ReaderState.restore("study")), "Restore study");

        verify(ReaderState.LIBRARY.equals(
            ReaderState.restore("invalid")), "Invalid route fallback");

        verify(!ReaderState.LIBRARY.equals(
            ReaderState.STUDY), "Distinct navigation routes");

        verify(!ReaderState.canStudy(),
            "No unauthorized Scripture access");

        System.out.println("TESTS_PASSED=" + passed);
    }
}