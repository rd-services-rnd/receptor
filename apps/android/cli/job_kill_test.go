package main

import (
	"bytes"
	"os"
	"path/filepath"
	"reflect"
	"strconv"
	"strings"
	"syscall"
	"testing"
)

func replaceJobSignal(t *testing.T, signal func(int, syscall.Signal) error) {
	original := signalJob
	signalJob = signal
	t.Cleanup(func() { signalJob = original })
}

func saveJobWithPID(t *testing.T, pid string) string {
	t.Helper()
	t.Setenv("RECEPTOR_HOME", t.TempDir())
	t.Setenv("RECEPTOR_SOCKET", "")
	dir := filepath.Join(jobsDir(), "j1")
	if err := os.MkdirAll(dir, 0o700); err != nil {
		t.Fatal(err)
	}
	for name, value := range map[string]string{"cmd": "synthetic", "pid": pid} {
		if err := os.WriteFile(filepath.Join(dir, name), []byte(value), 0o600); err != nil {
			t.Fatal(err)
		}
	}
	return dir
}

func TestJobKillRejectsInvalidPIDsWithoutProbing(t *testing.T) {
	replaceJobSignal(t, func(pid int, sig syscall.Signal) error { t.Fatalf("unexpected signal %d to %d", sig, pid); return nil })
	for _, pid := range []string{"bad", "0", "-3", "4294967296", "9223372036854775808"} {
		saveJobWithPID(t, pid)
		var out, stderr bytes.Buffer
		if code := run([]string{"job", "kill", "j1"}, strings.NewReader(""), &out, &stderr); code != exitFailed || out.Len() != 0 || stderr.Len() == 0 {
			t.Fatalf("pid %s got %d %q %q", pid, code, out.String(), stderr.String())
		}
	}
}

func TestJobKillUsesProbedPIDAndReportsOutcome(t *testing.T) {
	type call struct {
		pid int
		sig syscall.Signal
	}
	for _, c := range []struct {
		name           string
		group, process error
		blockExit      bool
		code           int
		output         string
	}{
		{"both succeed", nil, nil, false, exitOK, "killed j1\n"},
		{"no group", syscall.ESRCH, nil, false, exitOK, "killed j1\n"},
		{"group killed process", nil, syscall.ESRCH, false, exitOK, "killed j1\n"},
		{"already exited", syscall.ESRCH, syscall.ESRCH, false, exitOK, "j1 has already exited\n"},
		{"group denied", syscall.EPERM, nil, false, exitFailed, ""},
		{"process denied", nil, syscall.EPERM, false, exitFailed, ""},
		{"marker failed", nil, nil, true, exitFailed, ""},
	} {
		t.Run(c.name, func(t *testing.T) {
			dir := saveJobWithPID(t, "42")
			exit := filepath.Join(dir, "exit")
			var calls []call
			replaceJobSignal(t, func(pid int, sig syscall.Signal) error {
				calls = append(calls, call{pid, sig})
				if sig == 0 {
					if err := os.Remove(filepath.Join(dir, "pid")); err != nil {
						t.Fatal(err)
					}
					if c.blockExit {
						if err := os.Mkdir(exit, 0o700); err != nil {
							t.Fatal(err)
						}
					}
					return nil
				}
				if pid < 0 {
					return c.group
				}
				return c.process
			})
			var out, stderr bytes.Buffer
			code := run([]string{"job", "kill", "j1"}, strings.NewReader(""), &out, &stderr)
			if !reflect.DeepEqual(calls, []call{{42, 0}, {-42, syscall.SIGKILL}, {42, syscall.SIGKILL}}) {
				t.Fatalf("calls %v", calls)
			}
			if code != c.code || out.String() != c.output || (stderr.Len() > 0) != (code == exitFailed) {
				t.Fatalf("got %d %q %q", code, out.String(), stderr.String())
			}
			marker, err := os.ReadFile(exit)
			if c.output == "killed j1\n" {
				if err != nil || string(marker) != "137" {
					t.Fatalf("marker %q %v", marker, err)
				}
			} else if !c.blockExit && !os.IsNotExist(err) {
				t.Fatalf("unexpected marker %q %v", marker, err)
			}
		})
	}
}

func TestJobKillStopsAfterProbeForUnsafeOrUnavailableTargets(t *testing.T) {
	for _, c := range []struct {
		pid   int
		probe error
		code  int
	}{{1, nil, exitFailed}, {42, syscall.EPERM, exitFailed}, {42, syscall.ESRCH, exitOK}} {
		saveJobWithPID(t, strconv.Itoa(c.pid))
		replaceJobSignal(t, func(pid int, sig syscall.Signal) error {
			if pid != c.pid || sig != 0 {
				t.Fatalf("unexpected signal %d to %d", sig, pid)
			}
			return c.probe
		})
		var out, stderr bytes.Buffer
		code := run([]string{"job", "kill", "j1"}, strings.NewReader(""), &out, &stderr)
		if code != c.code || strings.Contains(out.String(), "killed") {
			t.Fatalf("got %d %q %q", code, out.String(), stderr.String())
		}
	}
}
