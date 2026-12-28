package main

import (
	"encoding/json"
	"fmt"
	"io"
	"net"
	"os"
)

const (
	socketVariable = "RECEPTOR_SOCKET"
	exitUsage      = 2
	exitUnavail    = 69
	exitSoftware   = 70
	exitDenied     = 77
)

type hello struct {
	V    int      `json:"v"`
	Op   string   `json:"op"`
	Argv []string `json:"argv"`
	Cwd  string   `json:"cwd,omitempty"`
}

type frame struct {
	T    string `json:"t"`
	D    string `json:"d,omitempty"`
	C    *int   `json:"c,omitempty"`
	Path string `json:"path,omitempty"`
}

func main() {
	os.Exit(run(os.Args[1:], os.Stdin, os.Stdout, os.Stderr))
}

func buildHello(args []string, cwd string) hello {
	if args == nil {
		args = []string{}
	}
	return hello{V: wireVersion, Op: wireCommand, Argv: args, Cwd: cwd}
}

func run(args []string, stdin io.Reader, stdout, stderr io.Writer) int {
	output := &checkedOutput{target: stdout}
	code := runCommand(args, stdin, output, stderr)
	if output.err != nil && code == exitOK {
		fmt.Fprintf(stderr, "receptor: couldn't write the output: %v\n", output.err)
		return exitSoftware
	}
	return code
}

func runCommand(args []string, stdin io.Reader, stdout, stderr io.Writer) int {
	checkLocal := func() int {
		if os.Getenv(socketVariable) == "" {
			return exitOK
		}
		return runBroker(args, stdin, io.Discard, stderr)
	}
	if len(args) == 1 && args[0] == "--version" {
		if code := checkLocal(); code != exitOK {
			return code
		}
		fmt.Fprintln(stdout, "receptor cli 1")
		return exitOK
	}
	if code, ok := local(args, stdout, stderr, checkLocal); ok {
		return code
	}
	return runBroker(args, stdin, stdout, stderr)
}

func runBroker(args []string, stdin io.Reader, stdout, stderr io.Writer) int {
	cwd, _ := os.Getwd()
	if i, found := findUpdateFileArg(args); found {
		file, code := openUpdateFile(args[i], cwd, stderr)
		if code != exitOK {
			return code
		}
		defer file.Close()
		stdin = file
		args = append(append([]string{}, args...), "--from-stdin")
	}
	conn, err := net.Dial("unix", os.Getenv(socketVariable))
	if err != nil {
		fmt.Fprintf(stderr, "receptor: can't reach the Receptor broker app (%v).\nIs it installed and running? Open it on the phone.\n", err)
		return exitUnavail
	}
	defer conn.Close()
	if err := json.NewEncoder(conn).Encode(buildHello(args, cwd)); err != nil {
		fmt.Fprintf(stderr, "receptor: %v\n", err)
		return exitUnavail
	}
	return newBrokerSession(conn, stdin, stdout, stderr, cwd, os.Getenv("HOME")).run()
}

func findUpdateFileArg(args []string) (int, bool) {
	if len(args) < 2 || args[0] != "update" || args[1] != "install" {
		return 0, false
	}
	for i := 2; i+1 < len(args); i++ {
		if args[i] == "--file" && args[i+1] != "-" {
			return i + 1, true
		}
	}
	return 0, false
}

func openUpdateFile(path, cwd string, stderr io.Writer) (*os.File, int) {
	real, inside := findInsideFileRoots(resolve(path, cwd), cwd)
	if !inside {
		fmt.Fprintln(stderr, outsideFileRoots(path))
		return nil, exitDenied
	}
	file, err := os.Open(real)
	if err != nil {
		fmt.Fprintf(stderr, "receptor update install: can't open %s: %v\n", path, err)
		return nil, exitUsage
	}
	return file, exitOK
}
