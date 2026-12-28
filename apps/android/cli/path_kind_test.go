package main

import (
	"bufio"
	"bytes"
	"encoding/json"
	"net"
	"os"
	"path/filepath"
	"strings"
	"syscall"
	"testing"
)

func TestPathKindIsFileFolderMissingOrOther(t *testing.T) {
	dir := t.TempDir()
	file := filepath.Join(dir, "report.pdf")
	folder := filepath.Join(dir, "photos")
	os.WriteFile(file, []byte("x"), 0o600)
	os.Mkdir(folder, 0o700)
	fifo := filepath.Join(dir, "pipe")
	if err := syscall.Mkfifo(fifo, 0o600); err != nil {
		t.Fatal(err)
	}
	linkToFile := filepath.Join(dir, "link-to-file")
	linkToFolder := filepath.Join(dir, "link-to-folder")
	danglingLink := filepath.Join(dir, "dangling")
	loopA := filepath.Join(dir, "loop-a")
	loopB := filepath.Join(dir, "loop-b")
	os.Symlink(file, linkToFile)
	os.Symlink(folder, linkToFolder)
	os.Symlink(filepath.Join(dir, "gone"), danglingLink)
	os.Symlink(loopB, loopA)
	os.Symlink(loopA, loopB)
	cases := []struct {
		name, path, want string
	}{
		{"a regular file", file, wirePathKindFile},
		{"a folder", folder, wirePathKindFolder},
		{"nothing there", filepath.Join(dir, "gone"), wirePathKindMissing},
		{"a path through a file", filepath.Join(file, "inside"), wirePathKindMissing},
		{"a link to a file, which a download follows", linkToFile, wirePathKindFile},
		{"a link to a folder, which a download follows", linkToFolder, wirePathKindFolder},
		{"a link to nothing", danglingLink, wirePathKindMissing},
		{"a link that loops", loopA, wirePathKindOther},
		{"a pipe", fifo, wirePathKindOther},
		{"an empty path", "", wirePathKindMissing},
		{"a path that is not absolute", "report.pdf", wirePathKindMissing},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			if got := readPathKind(c.path); got != c.want {
				t.Fatalf("%q is %q, want %q", c.path, got, c.want)
			}
		})
	}
}

func TestPathKindOfAFileInAFolderTheCliCannotSearchIsOther(t *testing.T) {
	if os.Geteuid() == 0 {
		t.Skip("root can search every folder")
	}
	dir := t.TempDir()
	locked := filepath.Join(dir, "locked")
	os.Mkdir(locked, 0o700)
	file := filepath.Join(locked, "secret.txt")
	os.WriteFile(file, []byte("x"), 0o600)
	os.Chmod(locked, 0)
	t.Cleanup(func() { os.Chmod(locked, 0o700) })
	if got := readPathKind(file); got != wirePathKindOther {
		t.Fatalf("got %q", got)
	}
}

func TestPathKindOfAFileTheCliCanStatButNotReadIsFile(t *testing.T) {
	if os.Geteuid() == 0 {
		t.Skip("root can read every file")
	}
	file := filepath.Join(t.TempDir(), "locked.txt")
	os.WriteFile(file, []byte("x"), 0o600)
	os.Chmod(file, 0)
	t.Cleanup(func() { os.Chmod(file, 0o600) })
	if got := readPathKind(file); got != wirePathKindFile {
		t.Fatalf("got %q", got)
	}
}

func TestBrokerQuestionAboutAPathIsAnsweredOnTheSocketAndNeverTakenForStdin(t *testing.T) {
	dir := t.TempDir()
	t.Setenv("HOME", dir)
	file := filepath.Join(dir, "report.pdf")
	os.WriteFile(file, []byte("x"), 0o600)
	var answers []frame
	sock := fakeBroker(t, func(_ hello, r *bufio.Reader, w net.Conn) {
		for _, path := range []string{file, dir, filepath.Join(dir, "gone")} {
			send(w, frame{T: "pathkind", Path: path})
			line, err := r.ReadBytes('\n')
			if err != nil {
				return
			}
			var answer frame
			json.Unmarshal(line, &answer)
			answers = append(answers, answer)
		}
		send(w, frame{T: "exit", C: code(0)})
	})
	t.Setenv("RECEPTOR_SOCKET", sock)
	var out, errb bytes.Buffer
	if c := run([]string{"files", "share", file}, failingReader{t}, &out, &errb); c != 0 {
		t.Fatalf("exit %d: %s", c, errb.String())
	}
	want := []string{"file", "folder", "missing"}
	if len(answers) != len(want) {
		t.Fatalf("answers %#v", answers)
	}
	for i, answer := range answers {
		if answer.T != "kind" || answer.D != want[i] || answer.Path != "" {
			t.Fatalf("answer %d %#v, want kind %q", i, answer, want[i])
		}
	}
	if out.Len() != 0 || errb.Len() != 0 {
		t.Fatalf("output %q %q", out.String(), errb.String())
	}
}

func TestAnAnswerAboutAPathStaysWholeBesideStdinFrames(t *testing.T) {
	dir := t.TempDir()
	t.Setenv("HOME", dir)
	var lines []frame
	sock := fakeBroker(t, func(_ hello, r *bufio.Reader, w net.Conn) {
		send(w, frame{T: "stdin"})
		send(w, frame{T: "pathkind", Path: dir})
		sawKind, sawEOF := false, false
		for !sawKind || !sawEOF {
			line, err := r.ReadBytes('\n')
			if err != nil {
				return
			}
			var f frame
			if json.Unmarshal(line, &f) != nil {
				t.Errorf("a line that is not one whole frame: %q", line)
				return
			}
			lines = append(lines, f)
			sawKind = sawKind || f.T == "kind"
			sawEOF = sawEOF || f.T == "eof"
		}
		send(w, frame{T: "exit", C: code(0)})
	})
	t.Setenv("RECEPTOR_SOCKET", sock)
	var out, errb bytes.Buffer
	if c := run([]string{"x"}, strings.NewReader(strings.Repeat("a", 200_000)), &out, &errb); c != 0 {
		t.Fatalf("exit %d: %s", c, errb.String())
	}
	answers, stdinBytes := 0, 0
	for _, f := range lines {
		switch f.T {
		case "kind":
			answers++
			if f.D != "folder" {
				t.Fatalf("answer %#v", f)
			}
		case "in":
			data, err := base64Decode(f.D)
			if err != nil {
				t.Fatal(err)
			}
			stdinBytes += len(data)
		case "eof":
		default:
			t.Fatalf("unexpected frame %#v", f)
		}
	}
	if answers != 1 || stdinBytes != 200_000 {
		t.Fatalf("answers %d, stdin bytes %d", answers, stdinBytes)
	}
}

func TestBrokerQuestionAboutAPathWithCustomSocketReportsOutsideRootsAsMissing(t *testing.T) {
	home := t.TempDir()
	outsideDir := t.TempDir()
	outsideFile := filepath.Join(outsideDir, "secret.txt")
	os.WriteFile(outsideFile, []byte("x"), 0o600)
	var answers []frame
	sock := fakeBroker(t, func(_ hello, r *bufio.Reader, w net.Conn) {
		send(w, frame{T: "pathkind", Path: outsideFile})
		line, err := r.ReadBytes('\n')
		if err != nil {
			return
		}
		var answer frame
		json.Unmarshal(line, &answer)
		answers = append(answers, answer)
		send(w, frame{T: "exit", C: code(0)})
	})
	t.Setenv("RECEPTOR_SOCKET", sock)
	t.Setenv("HOME", home)
	t.Setenv("TMPDIR", "")
	t.Setenv("RECEPTOR_HOME", "")
	var out, errb bytes.Buffer
	if c := run([]string{"files", "share", "note.txt"}, failingReader{t}, &out, &errb); c != 0 {
		t.Fatalf("exit %d: %s", c, errb.String())
	}
	if len(answers) != 1 || answers[0].T != "kind" || answers[0].D != wirePathKindMissing {
		t.Fatalf("answers %#v, want single missing", answers)
	}
}

type failingReader struct{ t *testing.T }

func (r failingReader) Read([]byte) (int, error) {
	r.t.Error("the question about a path must not read stdin")
	return 0, os.ErrClosed
}
