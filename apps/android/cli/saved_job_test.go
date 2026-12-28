package main

import (
	"bytes"
	"fmt"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"syscall"
	"testing"
)

func TestSavedJobNumbersKeepFallbacksAndOutput(t *testing.T) {
	home := t.TempDir()
	t.Setenv("HOME", home)
	t.Setenv("RECEPTOR_HOME", "")
	dir := filepath.Join(home, ".receptor/jobs/j1")
	if err := os.MkdirAll(dir, 0o700); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(dir, "cmd"), []byte("synthetic\ncommand"), 0o600); err != nil {
		t.Fatal(err)
	}
	write := func(name, value string) {
		path := filepath.Join(dir, name)
		if value == "missing" {
			if err := os.Remove(path); err != nil && !os.IsNotExist(err) {
				t.Fatal(err)
			}
			return
		}
		if err := os.WriteFile(path, []byte(value), 0o600); err != nil {
			t.Fatal(err)
		}
	}
	startedTimes := []struct{ saved, shown string }{
		{"missing", ""},
		{"", ""},
		{"bad", ""},
		{"0", "1970-01-01T00:00:00Z"},
		{"+1", "1970-01-01T00:00:00Z"},
		{"-1", "1969-12-31T23:59:59Z"},
		{" \n1760000000000\t", "2025-10-09T08:53:20Z"},
		{"9223372036854775807", "292278994-08-17T07:12:55Z"},
		{"9223372036854775808", ""},
	}
	exitCodes := []struct{ saved, shown string }{
		{"missing", ""},
		{"", ""},
		{"bad", ""},
		{"0", "0"},
		{"+3", "3"},
		{"-3", "-3"},
		{" 137\n", "137"},
		{"9223372036854775807", "9223372036854775807"},
		{"9223372036854775808", ""},
	}
	stateWithoutExit := []struct {
		savedPID string
		state    jobState
	}{
		{"missing", jobLost},
		{"bad", jobLost},
		{"0", jobLost},
		{"-1", jobLost},
		{strconv.Itoa(os.Getpid()), jobRunning},
	}
	for _, started := range startedTimes {
		for _, exit := range exitCodes {
			for _, pid := range stateWithoutExit {
				write("started", started.saved)
				write("exit", exit.saved)
				write("pid", pid.savedPID)
				state := fmt.Sprintf(`"state":"%s"`, pid.state)
				if exit.shown != "" {
					state = `"state":"done","exit":` + exit.shown
				}
				want := jobResult{stdout: fmt.Sprintf(`{"id":"j1",%s,"started":"%s","cmd":"synthetic\ncommand","log":"<home>/.receptor/jobs/j1/log"}`+"\n", state, started.shown)}
				if got := runInSavedHome(home, "job", "list", "--json"); got != want {
					t.Errorf("started %q, exit %q, pid %q\ngot  %+q\nwant %+q", started.saved, exit.saved, pid.savedPID, got, want)
				}
			}
		}
	}
}

func TestOverflowingSavedPIDIsLost(t *testing.T) {
	replaceJobSignal(t, func(pid int, sig syscall.Signal) error { t.Fatalf("unexpected signal %d to %d", sig, pid); return nil })
	home := t.TempDir()
	t.Setenv("HOME", home)
	t.Setenv("RECEPTOR_HOME", "")
	dir := filepath.Join(home, ".receptor/jobs/j1")
	if err := os.MkdirAll(dir, 0o700); err != nil {
		t.Fatal(err)
	}
	for name, value := range map[string]string{"cmd": "synthetic", "pid": "9223372036854775808"} {
		if err := os.WriteFile(filepath.Join(dir, name), []byte(value), 0o600); err != nil {
			t.Fatal(err)
		}
	}
	var stdout, stderr bytes.Buffer
	code := run([]string{"job", "list", "--json"}, strings.NewReader(""), &stdout, &stderr)
	expected := "{\"id\":\"j1\",\"state\":\"lost\",\"started\":\"\",\"cmd\":\"synthetic\",\"log\":\"<home>/.receptor/jobs/j1/log\"}\n"
	if code != 0 || strings.ReplaceAll(stdout.String(), home, "<home>") != expected || stderr.Len() != 0 {
		t.Fatalf("list got %d %q %q", code, stdout.String(), stderr.String())
	}
	stdout.Reset()
	stderr.Reset()
	code = run([]string{"job", "wait", "j1", "--timeout", "0"}, strings.NewReader(""), &stdout, &stderr)
	if code != exitFailed || stdout.String() != "[j1 lost: the runtime restarted while it ran]\n" || stderr.Len() != 0 {
		t.Fatalf("wait got %d %q %q", code, stdout.String(), stderr.String())
	}
}
