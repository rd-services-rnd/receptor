package main

import (
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"io"
	"os"
	"os/exec"
	"path/filepath"
	"sort"
	"strconv"
	"strings"
	"syscall"
	"time"
)

const (
	exitOK      = 0
	exitFailed  = 1
	exitTimeout = 124
	exitKilled  = 137
)

var signalJob = syscall.Kill

const notLocal = -1
const jobPollInterval = 500 * time.Millisecond

func local(args []string, stdout, stderr io.Writer, checkLocal func() int) (int, bool) {
	command, found := findLocalCommand(args)
	if !found {
		return notLocal, false
	}
	if code := checkLocal(); code != exitOK {
		return code, true
	}
	return command.run(args[2:], stdout, stderr), true
}

func jobsDir() string {
	home := os.Getenv("HOME")
	if h := os.Getenv("RECEPTOR_HOME"); h != "" {
		home = h
	}
	return filepath.Join(home, ".receptor", "jobs")
}

type jobState string

const (
	jobUnreadable jobState = ""
	jobDone       jobState = "done"
	jobRunning    jobState = "running"
	jobLost       jobState = "lost"
)

type jobInfo struct {
	pid         int
	processGone bool
	ID          string   `json:"id"`
	State       jobState `json:"state"`
	Exit        *int     `json:"exit,omitempty"`
	Started     string   `json:"started"`
	Cmd         string   `json:"cmd"`
	Log         string   `json:"log"`
}

func readJob(id string) (jobInfo, error) {
	dir := filepath.Join(jobsDir(), id)
	cmd, err := os.ReadFile(filepath.Join(dir, "cmd"))
	if err != nil {
		return jobInfo{State: jobUnreadable}, fmt.Errorf("no job %s", id)
	}
	j := jobInfo{ID: id, Cmd: string(cmd), Log: filepath.Join(dir, "log")}
	started := readSavedJobNumber(dir, jobStartedField, func(text string) (int64, error) {
		return strconv.ParseInt(text, 10, 64)
	}, recordCLIWarningLeavingDeliveryFailureToAndroid)
	if started.kind == numberValue {
		j.Started = time.UnixMilli(started.value).UTC().Format(time.RFC3339)
	}
	exit := readSavedJobNumber(dir, jobExitField, strconv.Atoi, recordCLIWarningLeavingDeliveryFailureToAndroid)
	if exit.kind == numberValue {
		j.Exit = &exit.value
		j.State = jobDone
		return j, nil
	}
	j.State = jobLost
	pid := readSavedJobNumber(dir, jobPIDField, parseJobPID, recordCLIWarningLeavingDeliveryFailureToAndroid)
	if pid.kind != numberValue || pid.value <= 0 {
		return j, nil
	}
	j.pid = pid.value
	switch signalJob(j.pid, 0) {
	case nil:
		j.State = jobRunning
	case syscall.ESRCH:
		j.processGone = true
	default:
		recordCLIWarningLeavingDeliveryFailureToAndroid("Job process check failed")
	}
	return j, nil
}

func parseJobPID(text string) (int, error) {
	pid, err := strconv.ParseInt(text, 10, 32)
	return int(pid), err
}

func killJob(j jobInfo, stdout, stderr io.Writer) int {
	if j.State == jobDone || j.processGone {
		fmt.Fprintf(stdout, "%s is already %s\n", j.ID, j.State)
		return exitOK
	}
	if j.State != jobRunning || j.pid <= 1 {
		fmt.Fprintf(stderr, "receptor job kill: cannot verify process for %s\n", j.ID)
		return exitFailed
	}
	groupErr := signalJob(-j.pid, syscall.SIGKILL)
	processErr := signalJob(j.pid, syscall.SIGKILL)
	if (groupErr != nil && groupErr != syscall.ESRCH) || (processErr != nil && processErr != syscall.ESRCH) {
		recordCLIWarningLeavingDeliveryFailureToAndroid("Job kill signal failed")
		fmt.Fprintf(stderr, "receptor job kill: could not stop %s\n", j.ID)
		return exitFailed
	}
	if groupErr == syscall.ESRCH && processErr == syscall.ESRCH {
		fmt.Fprintf(stdout, "%s has already exited\n", j.ID)
		return exitOK
	}
	path := filepath.Join(jobsDir(), j.ID, string(jobExitField))
	if err := os.WriteFile(path, []byte(strconv.Itoa(exitKilled)), 0o600); err != nil {
		recordCLIWarningLeavingDeliveryFailureToAndroid("Job exit marker write failed")
		fmt.Fprintf(stderr, "receptor job kill: could not save exit status for %s\n", j.ID)
		return exitFailed
	}
	fmt.Fprintf(stdout, "killed %s\n", j.ID)
	return exitOK
}

func jobCommand(sub string, args []string, stdout, stderr io.Writer) int {
	input, err := parseJobInput(sub, args, stderr)
	if err != nil {
		return exitUsage
	}
	if sub == "list" {
		entries, err := os.ReadDir(jobsDir())
		if err != nil && !os.IsNotExist(err) {
			recordCLIWarningLeavingDeliveryFailureToAndroid("Job directory read failed")
		}
		var jobs []jobInfo
		for _, e := range entries {
			if j, err := readJob(e.Name()); err == nil {
				jobs = append(jobs, j)
			} else {
				recordCLIWarningLeavingDeliveryFailureToAndroid("Stored job list entry read failed")
			}
		}
		sort.Slice(jobs, func(a, b int) bool { return jobs[a].Started > jobs[b].Started })
		if input.asJSON {
			enc := json.NewEncoder(stdout)
			for _, j := range jobs {
				enc.Encode(j)
			}
			return exitOK
		}
		if len(jobs) == 0 {
			fmt.Fprintln(stdout, "(no jobs)")
			return exitOK
		}
		fmt.Fprintln(stdout, "id\tstate\texit\tstarted\tcmd")
		for _, j := range jobs {
			code := ""
			if j.Exit != nil {
				code = strconv.Itoa(*j.Exit)
			}
			fmt.Fprintf(stdout, "%s\t%s\t%s\t%s\t%s\n", j.ID, j.State, code, j.Started, oneLine(j.Cmd, 60))
		}
		return exitOK
	}
	if len(input.ids) != 1 {
		fmt.Fprintf(stderr, "receptor job %s: give one job id (see 'receptor job list')\n", sub)
		return exitUsage
	}
	id := input.ids[0]
	j, err := readJob(id)
	if err != nil {
		fmt.Fprintf(stderr, "receptor job %s: %v\n", sub, err)
		return exitUsage
	}
	switch sub {
	case "log":
		printTail(j.Log, input.tailLines, stdout)
		return exitOK
	case "kill":
		return killJob(j, stdout, stderr)
	case "wait":
		deadline := time.Now().Add(time.Duration(input.timeoutSeconds) * time.Second)
		for j.State == jobRunning && time.Now().Before(deadline) {
			time.Sleep(jobPollInterval)
			j, err = readJob(id)
			if err != nil {
				recordCLIWarningLeavingDeliveryFailureToAndroid("Stored job wait read failed")
			}
		}
		if j.State == jobRunning {
			fmt.Fprintf(stderr, "receptor job wait: %s still running after %d s\n", id, input.timeoutSeconds)
			return exitTimeout
		}
		printTail(j.Log, input.tailLines, stdout)
		if j.Exit == nil {
			fmt.Fprintf(stdout, "[%s lost: the runtime restarted while it ran]\n", id)
			return exitFailed
		}
		fmt.Fprintf(stdout, "[%s exit %d]\n", id, *j.Exit)
		return *j.Exit
	}
	return exitUsage
}

func flagsBeforePositionals(args []string) []string {
	var flags, rest []string
	for i := 0; i < len(args); i++ {
		a := args[i]
		if strings.HasPrefix(a, "-") && len(a) > 1 {
			flags = append(flags, a)
			if !strings.Contains(a, "=") && a != "--json" && a != "-json" && i+1 < len(args) {
				flags = append(flags, args[i+1])
				i++
			}
		} else {
			rest = append(rest, a)
		}
	}
	return append(flags, rest...)
}

func printTail(path string, n int, w io.Writer) {
	b, err := os.ReadFile(path)
	if err != nil {
		return
	}
	text := string(b)
	if n > 0 {
		lines := strings.SplitAfter(text, "\n")
		if len(lines) > 0 && lines[len(lines)-1] == "" {
			lines = lines[:len(lines)-1]
		}
		if len(lines) > n {
			fmt.Fprintf(w, "[last %d of %d lines; full log: %s]\n", n, len(lines), path)
			lines = lines[len(lines)-n:]
		}
		text = strings.Join(lines, "")
	}
	io.WriteString(w, text)
	if text != "" && !strings.HasSuffix(text, "\n") {
		io.WriteString(w, "\n")
	}
}

func oneLine(s string, max int) string {
	s = strings.ReplaceAll(s, "\n", " ")
	if len(s) > max {
		return s[:max-1] + "…"
	}
	return s
}

func hashCommand(args []string, stdout, stderr io.Writer) int {
	if len(args) == 0 {
		fmt.Fprintln(stderr, "receptor files hash: give one or more files")
		return exitUsage
	}
	code := exitOK
	cwd, _ := os.Getwd()
	for _, p := range args {
		real, inside := findInsideFileRoots(p, cwd)
		if !inside {
			fmt.Fprintf(stderr, "receptor files hash: %s\n", outsideFileRoots(p))
			code = exitDenied
			continue
		}
		f, err := os.Open(real)
		if err != nil {
			fmt.Fprintf(stderr, "receptor files hash: %v\n", err)
			code = exitFailed
			continue
		}
		h := sha256.New()
		_, err = io.Copy(h, f)
		f.Close()
		if err != nil {
			fmt.Fprintf(stderr, "receptor files hash: %s: %v\n", p, err)
			code = exitFailed
			continue
		}
		fmt.Fprintf(stdout, "%s  %s\n", hex.EncodeToString(h.Sum(nil)), p)
	}
	return code
}

const androidLogCommand = "/system/bin/log"

func buildCLIWarning(message string) *exec.Cmd {
	return exec.Command(androidLogCommand, "-p", "w", "-t", "ReceptorCli", message)
}

func recordCLIWarningLeavingDeliveryFailureToAndroid(message string) {
	_ = buildCLIWarning(message).Run()
}
