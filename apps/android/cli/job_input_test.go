package main

import (
	"bytes"
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

type jobResult struct {
	code           int
	stdout, stderr string
}

func buildUsageError(sub, problem string) jobResult {
	usage := "Usage of receptor job " + sub + ":\n" +
		"  -json\n    \tJSON Lines output\n" +
		"  -tail int\n    \tlog/wait: last N lines (0 for all) (default 100)\n" +
		"  -timeout int\n    \twait: seconds to wait (default 600)\n"
	return jobResult{code: exitUsage, stderr: problem + usage}
}

func runInSavedHome(home string, args ...string) jobResult {
	var stdout, stderr bytes.Buffer
	code := run(args, strings.NewReader(""), &stdout, &stderr)
	return jobResult{
		code:   code,
		stdout: strings.ReplaceAll(stdout.String(), home, "<home>"),
		stderr: strings.ReplaceAll(stderr.String(), home, "<home>"),
	}
}

func saveFinishedJob(t *testing.T) string {
	t.Helper()
	home := t.TempDir()
	t.Setenv("HOME", home)
	t.Setenv("RECEPTOR_HOME", "")
	dir := filepath.Join(home, ".receptor/jobs/j1")
	if err := os.MkdirAll(dir, 0o700); err != nil {
		t.Fatal(err)
	}
	for name, value := range map[string]string{"cmd": "echo synthetic", "started": "1760000000000", "exit": "3", "log": "a\nb\nc\n"} {
		if err := os.WriteFile(filepath.Join(dir, name), []byte(value), 0o600); err != nil {
			t.Fatal(err)
		}
	}
	return home
}

func TestJobFlagsWorkInAnyOrder(t *testing.T) {
	home := saveFinishedJob(t)

	table := jobResult{stdout: "id\tstate\texit\tstarted\tcmd\nj1\tdone\t3\t2025-10-09T08:53:20Z\techo synthetic\n"}
	asJSON := jobResult{stdout: `{"id":"j1","state":"done","exit":3,"started":"2025-10-09T08:53:20Z","cmd":"echo synthetic","log":"<home>/.receptor/jobs/j1/log"}` + "\n"}
	wholeLog := "a\nb\nc\n"
	lastTwoLines := "[last 2 of 3 lines; full log: <home>/.receptor/jobs/j1/log]\nb\nc\n"
	needsOneID := "receptor job %s: give one job id (see 'receptor job list')\n"
	noSuchJob := "receptor job %s: no job missing\n"

	cases := []struct {
		args    []string
		list    jobResult
		log     string
		refusal string
	}{
		{args: nil, list: table, refusal: needsOneID},
		{args: []string{"j1"}, list: table, log: wholeLog},
		{args: []string{"--", "j1"}, list: table, log: wholeLog},
		{args: []string{"j1", "extra"}, list: table, refusal: needsOneID},
		{args: []string{"missing"}, list: table, refusal: noSuchJob},
		{args: []string{"j1", "--json"}, list: asJSON, log: wholeLog},
		{args: []string{"--json", "j1"}, list: asJSON, log: wholeLog},
		{args: []string{"j1", "-json"}, list: asJSON, log: wholeLog},
		{args: []string{"j1", "--json=false"}, list: table, log: wholeLog},
		{args: []string{"--json", "false", "j1"}, list: asJSON, refusal: needsOneID},
		{args: []string{"j1", "--tail", "0"}, list: table, log: wholeLog},
		{args: []string{"j1", "--tail", "-2"}, list: table, log: wholeLog},
		{args: []string{"j1", "--tail=2"}, list: table, log: lastTwoLines},
		{args: []string{"j1", "--timeout", "-1"}, list: table, log: wholeLog},
		{args: []string{"j1", "--timeout=0"}, list: table, log: wholeLog},
	}
	for _, c := range cases {
		wanted := map[string]jobResult{
			"list": c.list,
			"log":  {stdout: c.log},
			"wait": {code: 3, stdout: c.log + "[j1 exit 3]\n"},
			"kill": {stdout: "j1 is already done\n"},
		}
		for sub, want := range wanted {
			if c.refusal != "" && sub != "list" {
				want = jobResult{code: exitUsage, stderr: fmt.Sprintf(c.refusal, sub)}
			}
			t.Run(fmt.Sprintf("%s %q", sub, c.args), func(t *testing.T) {
				if got := runInSavedHome(home, append([]string{"job", sub}, c.args...)...); got != want {
					t.Errorf("got  %+q\nwant %+q", got, want)
				}
			})
		}
	}
}

func TestBadJobFlagsPrintTheProblemAndUsage(t *testing.T) {
	home := saveFinishedJob(t)
	cases := []struct {
		args    []string
		problem string
	}{
		{[]string{"--help"}, ""},
		{[]string{"j1", "--bad"}, "flag provided but not defined: -bad\n"},
		{[]string{"j1", "--tail"}, "invalid value \"j1\" for flag -tail: parse error\n"},
		{[]string{"j1", "--timeout", "bad"}, "invalid value \"bad\" for flag -timeout: parse error\n"},
	}
	for _, c := range cases {
		for _, sub := range []string{"list", "log", "wait", "kill"} {
			t.Run(fmt.Sprintf("%s %q", sub, c.args), func(t *testing.T) {
				want := buildUsageError(sub, c.problem)
				if got := runInSavedHome(home, append([]string{"job", sub}, c.args...)...); got != want {
					t.Errorf("got  %+q\nwant %+q", got, want)
				}
			})
		}
	}
}
