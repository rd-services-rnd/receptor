package main

import (
	"os"
	"path/filepath"
	"reflect"
	"strconv"
	"testing"
)

func TestSavedNumbersDistinguishMissingInvalidUnreadableAndZero(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, string(jobPIDField))
	cases := []struct {
		text  string
		kind  savedNumberKind
		value int
		event string
	}{
		{"missing", numberMissing, 0, ""},
		{"0", numberValue, 0, ""},
		{" \n-3\t", numberValue, -3, ""},
		{"synthetic-private-content", numberInvalid, 0, "Invalid stored job number"},
		{"9223372036854775808", numberInvalid, int(^uint(0) >> 1), "Invalid stored job number"},
		{"-9223372036854775809", numberInvalid, -int(^uint(0)>>1) - 1, "Invalid stored job number"},
		{"directory", numberUnreadable, 0, "Stored job number read failed"},
	}
	for _, c := range cases {
		if err := os.RemoveAll(path); err != nil {
			t.Fatal(err)
		}
		if c.text == "directory" {
			if err := os.Mkdir(path, 0o700); err != nil {
				t.Fatal(err)
			}
		} else if c.text != "missing" {
			if err := os.WriteFile(path, []byte(c.text), 0o600); err != nil {
				t.Fatal(err)
			}
		}
		var events []string
		got := readSavedJobNumber(dir, jobPIDField, strconv.Atoi, func(event string) { events = append(events, event) })
		if got.kind != c.kind || got.value != c.value {
			t.Fatalf("got %+v", got)
		}
		var expected []string
		if c.event != "" {
			expected = []string{c.event}
		}
		if !reflect.DeepEqual(events, expected) {
			t.Fatalf("events %q", events)
		}
	}
}

func TestCLIWarningUsesAndroidLoggingWithoutCommandOutput(t *testing.T) {
	command := buildCLIWarning("Invalid stored job number")
	if !reflect.DeepEqual(command.Args, []string{"/system/bin/log", "-p", "w", "-t", "ReceptorCli", "Invalid stored job number"}) {
		t.Fatalf("args %q", command.Args)
	}
	if command.Stdin != nil || command.Stdout != nil || command.Stderr != nil {
		t.Fatal("logging must not use command streams")
	}
}
