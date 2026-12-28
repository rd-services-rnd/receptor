package main

import (
	"bufio"
	"bytes"
	"net"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func confinedHome(t *testing.T) (home, outside string) {
	t.Helper()
	base := t.TempDir()
	home = filepath.Join(base, "home")
	outside = filepath.Join(base, "shared_prefs")
	os.MkdirAll(home, 0o700)
	os.MkdirAll(outside, 0o700)
	t.Setenv("HOME", home)
	t.Setenv("TMPDIR", filepath.Join(home, "tmp"))
	t.Setenv("RECEPTOR_HOME", "")
	return home, outside
}

func TestFileRootsFollowSymlinksAndDotDot(t *testing.T) {
	home, outside := confinedHome(t)
	os.WriteFile(filepath.Join(outside, "runtime.xml"), []byte("secret"), 0o600)
	os.Symlink(outside, filepath.Join(home, "prefs"))
	os.Symlink(filepath.Join(outside, "runtime.xml"), filepath.Join(home, "link.xml"))
	os.Symlink(filepath.Join(outside, "missing"), filepath.Join(home, "dangling"))
	os.MkdirAll(filepath.Join(home, "notes"), 0o700)
	cases := map[string]bool{
		filepath.Join(home, "notes", "a.txt"):         true,
		filepath.Join(home, "new", "deeper", "b.txt"): true,
		filepath.Join(home, "tmp", "c.txt"):           true,
		"/storage/emulated/0/Download/a.pdf":          true,
		"/sdcard/Download/a.pdf":                      true,
		filepath.Join(outside, "runtime.xml"):         false,
		filepath.Join(home, "prefs", "runtime.xml"):   false,
		filepath.Join(home, "link.xml"):               false,
		filepath.Join(home, "dangling"):               false,
		home + "/prefs/../x":                          false,
		home + "/../shared_prefs/runtime.xml":         false,
		"/storageX/a":                                 false,
	}
	for path, want := range cases {
		if _, got := findInsideFileRoots(path, "/"); got != want {
			t.Errorf("%s: got %v, want %v", path, got, want)
		}
	}
	_, notesInside := findInsideFileRoots("notes/a.txt", home)
	_, prefsInside := findInsideFileRoots("../shared_prefs/runtime.xml", home)
	if !notesInside || prefsInside {
		t.Error("relative paths are resolved from the working directory")
	}
}

func TestHashRefusesAFileOutsideTheRoots(t *testing.T) {
	home, outside := confinedHome(t)
	secret := filepath.Join(outside, "runtime.xml")
	os.WriteFile(secret, []byte("abc"), 0o600)
	os.Symlink(secret, filepath.Join(home, "link.xml"))
	var out, errb bytes.Buffer
	if c := run([]string{"files", "hash", secret, filepath.Join(home, "link.xml")}, strings.NewReader(""), &out, &errb); c != exitDenied {
		t.Fatalf("exit %d", c)
	}
	if out.String() != "" || strings.Count(errb.String(), "is outside your home") != 2 {
		t.Fatalf("out %q err %q", out.String(), errb.String())
	}
}

func TestOutRefusesAPathOutsideTheRootsAndWritesNothing(t *testing.T) {
	home, outside := confinedHome(t)
	os.Symlink(outside, filepath.Join(home, "prefs"))
	sock := fakeBroker(t, func(h hello, r *bufio.Reader, w net.Conn) {
		send(w, frame{T: "fopen", Path: "~/prefs/runtime.xml"})
		send(w, frame{T: "fdata", D: base64Encode([]byte("planted"))})
		send(w, frame{T: "fclose"})
		send(w, frame{T: "exit", C: code(0)})
	})
	t.Setenv("RECEPTOR_SOCKET", sock)
	var out, errb bytes.Buffer
	if c := run([]string{"content", "query"}, strings.NewReader(""), &out, &errb); c != exitDenied {
		t.Fatalf("exit %d: %s", c, errb.String())
	}
	if _, err := os.Stat(filepath.Join(outside, "runtime.xml")); !os.IsNotExist(err) {
		t.Fatalf("file written outside the roots: %v", err)
	}
	if !strings.Contains(errb.String(), "is outside your home") {
		t.Fatalf("err %q", errb.String())
	}
}
