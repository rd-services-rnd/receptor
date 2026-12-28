package main

import (
	"bufio"
	"bytes"
	"encoding/json"
	"errors"
	"fmt"
	"net"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func fakeBroker(t *testing.T, handle func(h hello, r *bufio.Reader, w net.Conn)) string {
	t.Helper()
	name := fmt.Sprintf("@receptor-test-%d-%s", os.Getpid(), t.Name())
	l, err := net.Listen("unix", name)
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { l.Close() })
	go func() {
		c, err := l.Accept()
		if err != nil {
			return
		}
		defer c.Close()
		r := bufio.NewReader(c)
		line, _ := r.ReadBytes('\n')
		var h hello
		json.Unmarshal(line, &h)
		handle(h, r, c)
	}()
	return name
}

func send(w net.Conn, f frame) { b, _ := json.Marshal(f); w.Write(append(b, '\n')) }
func code(c int) *int          { return &c }

func TestUpdateInstallRefusesAFileOutsideFileRoots(t *testing.T) {
	t.Setenv("RECEPTOR_SOCKET", filepath.Join(t.TempDir(), "broker.sock"))
	t.Setenv("HOME", t.TempDir())
	t.Setenv("TMPDIR", "")
	t.Setenv("RECEPTOR_HOME", "")
	other := filepath.Join(t.TempDir(), "update.apk")
	if err := os.WriteFile(other, []byte("private"), 0600); err != nil {
		t.Fatal(err)
	}
	var out, stderr bytes.Buffer
	if actual := run([]string{"update", "install", "--file", other}, strings.NewReader(""), &out, &stderr); actual != exitDenied {
		t.Fatalf("exit %d, stderr %q", actual, stderr.String())
	}
	if stderr.String() != outsideFileRoots(other)+"\n" {
		t.Fatalf("stderr %q", stderr.String())
	}
}

func TestRelaysOutputAndExitCode(t *testing.T) {
	var got hello
	sock := fakeBroker(t, func(h hello, r *bufio.Reader, w net.Conn) {
		got = h
		send(w, frame{T: "out", D: "battery: 80\n"})
		send(w, frame{T: "err", D: "warn\n"})
		send(w, frame{T: "exit", C: code(3)})
	})
	t.Setenv("RECEPTOR_SOCKET", sock)
	var out, errb bytes.Buffer
	if c := run([]string{"status", "--json"}, strings.NewReader(""), &out, &errb); c != 3 {
		t.Fatalf("exit %d", c)
	}
	if out.String() != "battery: 80\n" || errb.String() != "warn\n" {
		t.Fatalf("out %q err %q", out.String(), errb.String())
	}
	if got.V != 1 || got.Op != "cmd" || strings.Join(got.Argv, " ") != "status --json" {
		t.Fatalf("hello %+v", got)
	}
}

func TestShellLocalCommandsRefuseAnEndedGrant(t *testing.T) {
	for _, args := range [][]string{{"job", "list"}, {"files", "hash", "sample"}, {"--version"}} {
		t.Run(args[0], func(t *testing.T) {
			received := make(chan hello, 1)
			sock := fakeBroker(t, func(h hello, _ *bufio.Reader, w net.Conn) {
				received <- h
				send(w, frame{T: "err", D: "receptor: this call's grant has ended.\n"})
				send(w, frame{T: "exit", C: code(exitDenied)})
			})
			t.Setenv("RECEPTOR_SOCKET", sock)
			var out, errb bytes.Buffer
			if actual := run(args, strings.NewReader(""), &out, &errb); actual != exitDenied {
				t.Fatalf("exit %d", actual)
			}
			if h := <-received; strings.Join(h.Argv, " ") != strings.Join(args, " ") {
				t.Fatalf("hello %+v", h)
			}
			if out.Len() != 0 || !strings.Contains(errb.String(), "grant has ended") {
				t.Fatalf("out %q err %q", out.String(), errb.String())
			}
		})
	}
}

func TestStdinAndFiles(t *testing.T) {
	dir := t.TempDir()
	sock := fakeBroker(t, func(h hello, r *bufio.Reader, w net.Conn) {
		send(w, frame{T: "stdin"})
		var data []byte
		for {
			line, err := r.ReadBytes('\n')
			if err != nil {
				return
			}
			var f frame
			json.Unmarshal(line, &f)
			if f.T == "eof" {
				break
			}
			b, _ := base64Decode(f.D)
			data = append(data, b...)
		}
		send(w, frame{T: "fopen", Path: "sub/echo.txt"})
		send(w, frame{T: "fdata", D: base64Encode(data)})
		send(w, frame{T: "fclose"})
		send(w, frame{T: "exit", C: code(0)})
	})
	t.Setenv("RECEPTOR_SOCKET", sock)
	t.Setenv("HOME", dir)
	wd, _ := os.Getwd()
	os.Chdir(dir)
	defer os.Chdir(wd)
	var out, errb bytes.Buffer
	if c := run([]string{"x"}, strings.NewReader("piped input"), &out, &errb); c != 0 {
		t.Fatalf("exit %d: %s", c, errb.String())
	}
	b, err := os.ReadFile(filepath.Join(dir, "sub/echo.txt"))
	if err != nil || string(b) != "piped input" {
		t.Fatalf("file %q %v", b, err)
	}
}

func TestUpdateInstallSendsTheFileAsStdinBecauseTheBrokerCannotOpenIt(t *testing.T) {
	home := t.TempDir()
	t.Setenv("HOME", home)
	apk := filepath.Join(home, "receptor.apk")
	os.WriteFile(apk, []byte("apk bytes"), 0o600)
	var got hello
	var data []byte
	sock := fakeBroker(t, func(h hello, r *bufio.Reader, w net.Conn) {
		got = h
		send(w, frame{T: "stdin"})
		for {
			line, err := r.ReadBytes('\n')
			if err != nil {
				return
			}
			var f frame
			json.Unmarshal(line, &f)
			if f.T == "eof" {
				break
			}
			b, _ := base64Decode(f.D)
			data = append(data, b...)
		}
		send(w, frame{T: "exit", C: code(0)})
	})
	t.Setenv("RECEPTOR_SOCKET", sock)
	var out, errb bytes.Buffer
	if c := run([]string{"update", "install", "--file", apk}, strings.NewReader("ignored"), &out, &errb); c != 0 {
		t.Fatalf("exit %d: %s", c, errb.String())
	}
	if strings.Join(got.Argv, " ") != "update install --file "+apk+" --from-stdin" {
		t.Fatalf("argv %q", got.Argv)
	}
	if string(data) != "apk bytes" {
		t.Fatalf("stdin %q", data)
	}
}

func TestBrokerMissing(t *testing.T) {
	t.Setenv("RECEPTOR_SOCKET", "@receptor-nobody-home")
	var out, errb bytes.Buffer
	if c := run([]string{"status"}, strings.NewReader(""), &out, &errb); c != exitUnavail {
		t.Fatalf("exit %d", c)
	}
}

func TestJobs(t *testing.T) {
	home := t.TempDir()
	t.Setenv("HOME", home)
	t.Setenv("RECEPTOR_HOME", "")
	dir := filepath.Join(home, ".receptor/jobs/jabc")
	os.MkdirAll(dir, 0o700)
	os.WriteFile(filepath.Join(dir, "cmd"), []byte("echo hi"), 0o600)
	os.WriteFile(filepath.Join(dir, "started"), []byte("1760000000000"), 0o600)
	os.WriteFile(filepath.Join(dir, "log"), []byte("a\nb\nc\n"), 0o600)
	os.WriteFile(filepath.Join(dir, "exit"), []byte("3"), 0o600)

	var out, errb bytes.Buffer
	if c := run([]string{"job", "list"}, strings.NewReader(""), &out, &errb); c != 0 || !strings.Contains(out.String(), "jabc\tdone\t3") {
		t.Fatalf("list %d %q %q", c, out.String(), errb.String())
	}
	out.Reset()
	if c := run([]string{"job", "wait", "jabc", "--tail", "2"}, strings.NewReader(""), &out, &errb); c != 3 {
		t.Fatalf("wait exit %d", c)
	}
	if !strings.Contains(out.String(), "b\nc\n[jabc exit 3]") {
		t.Fatalf("wait out %q", out.String())
	}
	if c := run([]string{"job", "log", "nope"}, strings.NewReader(""), &out, &errb); c != exitUsage {
		t.Fatalf("missing job %d", c)
	}
}

type fullDisk struct{}

func (fullDisk) Write([]byte) (int, error) { return 0, errors.New("no space left") }

func TestOutputThatCannotBeWrittenFailsTheCommand(t *testing.T) {
	for _, test := range []struct {
		name       string
		args       []string
		brokerCode int
		expected   int
	}{
		{"answer from the broker", []string{"device", "battery"}, exitOK, exitSoftware},
		{"answer made here", []string{"--version"}, exitOK, exitSoftware},
		{"refused by the broker", []string{"device", "battery"}, exitDenied, exitDenied},
	} {
		t.Run(test.name, func(t *testing.T) {
			t.Setenv("RECEPTOR_SOCKET", fakeBroker(t, func(h hello, r *bufio.Reader, w net.Conn) {
				send(w, frame{T: frameOut, D: "text"})
				send(w, frame{T: frameExit, C: code(test.brokerCode)})
			}))
			var stderr bytes.Buffer
			if actual := run(test.args, strings.NewReader(""), fullDisk{}, &stderr); actual != test.expected {
				t.Fatalf("exit %d, stderr %q", actual, stderr.String())
			}
			if isReported := strings.Contains(stderr.String(), "couldn't write the output: no space left"); isReported != (test.expected == exitSoftware) {
				t.Fatalf("stderr %q", stderr.String())
			}
		})
	}
}

func TestHash(t *testing.T) {
	dir := t.TempDir()
	t.Setenv("HOME", dir)
	p := filepath.Join(dir, "x")
	os.WriteFile(p, []byte("abc"), 0o600)
	var out, errb bytes.Buffer
	if c := run([]string{"files", "hash", p}, strings.NewReader(""), &out, &errb); c != exitOK {
		t.Fatalf("exit %d, stderr %q", c, errb.String())
	}
	if !strings.HasPrefix(out.String(), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad") {
		t.Fatalf("hash %q", out.String())
	}
}

func TestFetchKeepsExistingFilesAndRemovesIncompleteDownloads(t *testing.T) {
	home := t.TempDir()
	t.Setenv("HOME", home)
	path := filepath.Join(home, "inbox", "note")
	for _, complete := range []bool{false, true} {
		t.Run(fmt.Sprint(complete), func(t *testing.T) {
			sock := fakeBroker(t, func(h hello, r *bufio.Reader, w net.Conn) {
				send(w, frame{T: frameFileNew, Path: path})
				send(w, frame{T: frameFileData, D: base64Encode([]byte("text"))})
				if complete {
					send(w, frame{T: frameFileClose})
					send(w, frame{T: frameExit, C: code(0)})
				}
			})
			t.Setenv("RECEPTOR_SOCKET", sock)
			var out, errb bytes.Buffer
			run([]string{"files", "fetch", "link"}, strings.NewReader(""), &out, &errb)
			data, err := os.ReadFile(path)
			if complete && (err != nil || string(data) != "text") {
				t.Fatal("missing download", err)
			}
			if !complete && !os.IsNotExist(err) {
				t.Fatal("partial file survived")
			}
		})
	}
	if _, err := createIncomingFile(home, path); err == nil {
		t.Fatal("existing file overwritten")
	}
	if err := os.Symlink(t.TempDir(), filepath.Join(home, "elsewhere")); err != nil {
		t.Fatal(err)
	}
	if _, err := createIncomingFile(home, filepath.Join(home, "elsewhere", "file")); err == nil {
		t.Fatal("escaped home")
	}
}
