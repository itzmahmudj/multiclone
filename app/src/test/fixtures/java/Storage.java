package dev.echo.sample;

public class Storage extends android.content.ContentProvider {
    public boolean onCreate() { return true; }
    public android.database.Cursor query(android.net.Uri u, String[] p, String s, String[] a, String o) {
        return new android.database.MatrixCursor(new String[]{"id"});
    }
    public String getType(android.net.Uri u) { return "vnd.android.cursor.dir/echo"; }
    public android.net.Uri insert(android.net.Uri u, android.content.ContentValues v) {
        throw new UnsupportedOperationException();
    }
    public int delete(android.net.Uri u, String w, String[] a) { throw new UnsupportedOperationException(); }
    public int update(android.net.Uri u, android.content.ContentValues v, String w, String[] a) {
        throw new UnsupportedOperationException();
    }
}
