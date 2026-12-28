package main

import (
	"bufio"
	"bytes"
	"encoding/json"
	"fmt"
	"net"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func fakeRawBroker(t *testing.T, handle func(raw []byte, r *bufio.Reader, w net.Conn)) string {
	t.Helper()
	name := fmt.Sprintf("@receptor-test-raw-%d-%s", os.Getpid(), t.Name())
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
		handle(line, r, c)
	}()
	return name
}

func TestTheHelloNeverSaysWhoIsCalling(t *testing.T) {
	rawCh := make(chan []byte, 1)
	sock := fakeRawBroker(t, func(raw []byte, _ *bufio.Reader, w net.Conn) {
		rawCh <- raw
		send(w, frame{T: "out", D: "ok\n"})
		send(w, frame{T: "exit", C: code(0)})
	})
	t.Setenv("RECEPTOR_SOCKET", sock)
	t.Setenv("HOME", t.TempDir())
	var out, errb bytes.Buffer
	if c := run([]string{"status", "--json"}, strings.NewReader(""), &out, &errb); c != 0 {
		t.Fatalf("exit %d err %q", c, errb.String())
	}
	var fields map[string]any
	if err := json.Unmarshal(<-rawCh, &fields); err != nil {
		t.Fatal(err)
	}
	for _, forbidden := range []string{"grant", "home", "call", "check_local"} {
		if _, present := fields[forbidden]; present {
			t.Fatalf("unexpected field %q in %v", forbidden, fields)
		}
	}
	if fields["v"] != float64(1) || fields["op"] != "cmd" {
		t.Fatalf("unexpected hello %v", fields)
	}
}

func TestLocalPreflightsAskTheBrokerAndRunLocallyWhenAdmitted(t *testing.T) {
	home := t.TempDir()
	sample := filepath.Join(home, "sample.txt")
	if err := os.WriteFile(sample, []byte("abc"), 0o600); err != nil {
		t.Fatal(err)
	}
	cases := []struct {
		name   string
		args   []string
		expect string
	}{
		{"version", []string{"--version"}, "receptor cli 1\n"},
		{"job", []string{"job", "list"}, "(no jobs)\n"},
		{"hash", []string{"files", "hash", sample}, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			rawCh := make(chan []byte, 1)
			sock := fakeRawBroker(t, func(raw []byte, _ *bufio.Reader, w net.Conn) {
				rawCh <- raw
				send(w, frame{T: "out", D: "ignored broker stdout\n"})
				send(w, frame{T: "exit", C: code(exitOK)})
			})
			t.Setenv("RECEPTOR_SOCKET", sock)
			t.Setenv("RECEPTOR_HOME", "")
			t.Setenv("HOME", home)
			var out, errb bytes.Buffer
			if c := run(tc.args, strings.NewReader(""), &out, &errb); c != exitOK {
				t.Fatalf("exit %d err %q", c, errb.String())
			}
			var fields map[string]any
			if err := json.Unmarshal(<-rawCh, &fields); err != nil {
				t.Fatal(err)
			}
			for _, forbidden := range []string{"grant", "home", "call", "check_local"} {
				if _, present := fields[forbidden]; present {
					t.Fatalf("unexpected field %q in %v", forbidden, fields)
				}
			}
			if !strings.Contains(out.String(), tc.expect) || strings.Contains(out.String(), "ignored broker stdout") {
				t.Fatalf("out %q", out.String())
			}
		})
	}
}

func TestLocalPreflightsRefuseWhenBrokerRefuses(t *testing.T) {
	for _, args := range [][]string{{"--version"}, {"job", "list"}, {"files", "hash", "sample"}} {
		t.Run(args[0], func(t *testing.T) {
			sock := fakeRawBroker(t, func(_ []byte, _ *bufio.Reader, w net.Conn) {
				send(w, frame{T: "err", D: "receptor: paused\n"})
				send(w, frame{T: "exit", C: code(exitUnavail)})
			})
			t.Setenv("RECEPTOR_SOCKET", sock)
			var out, errb bytes.Buffer
			if actual := run(args, strings.NewReader(""), &out, &errb); actual != exitUnavail {
				t.Fatalf("exit %d", actual)
			}
			if out.Len() != 0 || !strings.Contains(errb.String(), "paused") {
				t.Fatalf("out %q err %q", out.String(), errb.String())
			}
		})
	}
}
