package main

import (
	"bufio"
	"bytes"
	"fmt"
	"net"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestBrokerRepliesKeepWholeFrameValidationAndEndOfStreamOrder(t *testing.T) {
	cases := []struct {
		raw      string
		code     int
		out, err string
	}{
		{"null\n", 69, "", "receptor: the broker closed the connection early\n"},
		{"{}\n", 69, "", "receptor: the broker closed the connection early\n"},
		{"{\"t\":\"unknown\",\"d\":\"ignored\"}\n{\"t\":\"exit\",\"c\":7}", 7, "", ""},
		{"{\"t\":\"out\",\"d\":\"kept\"}\n{\"t\":\"err\",\"d\":\"error\"}\n{\"t\":\"exit\",\"c\":0}", 0, "kept", "error"},
		{"{\"t\":\"exit\"}", 70, "", ""},
		{"{\"t\":\"exit\",\"c\":null}", 70, "", ""},
		{"{\"t\":\"exit\",\"c\":-3}", -3, "", ""},
		{"{\"t\":\"exit\",\"c\":0,\"extra\":[]}", 0, "", ""},
		{"{\"t\":\"out\",\"d\":null}\n{\"t\":\"exit\",\"c\":0}", 0, "", ""},
		{"{\"t\":\"unknown\",\"c\":false}", 70, "", "receptor: bad reply from broker: json: cannot unmarshal bool into Go struct field frame.c of type int\n"},
		{"{\"t\":1}", 70, "", "receptor: bad reply from broker: json: cannot unmarshal number into Go struct field frame.t of type string\n"},
		{"{", 70, "", "receptor: bad reply from broker: unexpected end of JSON input\n"},
	}
	for i, c := range cases {
		t.Run(fmt.Sprint(i), func(t *testing.T) {
			sock := fakeBroker(t, func(_ hello, _ *bufio.Reader, w net.Conn) { fmt.Fprint(w, c.raw) })
			t.Setenv("RECEPTOR_SOCKET", sock)
			var out, err bytes.Buffer
			code := run([]string{"status"}, strings.NewReader(""), &out, &err)
			if code != c.code || out.String() != c.out || err.String() != c.err {
				t.Fatalf("got %d %q %q", code, out.String(), err.String())
			}
		})
	}
}

func TestFileRepliesKeepBase64BytesAndOpenFileErrorOrder(t *testing.T) {
	cases := []struct {
		encoded string
		open    bool
		code    int
		data    string
	}{
		{"YQ==", false, 70, ""}, {"bad", false, 70, ""}, {"", true, 0, ""},
		{"YQ==", true, 0, "a"}, {"YQ==\r\n", true, 0, "a"},
		{"YQ", true, 70, ""}, {"YQ==!", true, 70, ""}, {"YQ__", true, 70, ""},
	}
	for i, c := range cases {
		t.Run(fmt.Sprint(i), func(t *testing.T) {
			home := t.TempDir()
			t.Setenv("HOME", home)
			path := filepath.Join(home, "received.bin")
			sock := fakeBroker(t, func(_ hello, _ *bufio.Reader, w net.Conn) {
				if c.open {
					send(w, frame{T: "fopen", Path: path})
				}
				send(w, frame{T: "fdata", D: c.encoded})
				send(w, frame{T: "fclose"})
				send(w, frame{T: "exit", C: code(0)})
			})
			t.Setenv("RECEPTOR_SOCKET", sock)
			var out, err bytes.Buffer
			got := run([]string{"status"}, strings.NewReader(""), &out, &err)
			if got != c.code || out.Len() != 0 || err.Len() != 0 {
				t.Fatalf("got %d %q %q", got, out.String(), err.String())
			}
			if c.open {
				data, err := os.ReadFile(path)
				if err != nil || string(data) != c.data {
					t.Fatalf("file %q, error %v", data, err)
				}
			} else if _, err := os.Stat(path); !os.IsNotExist(err) {
				t.Fatalf("unexpected destination: %v", err)
			}
		})
	}
}

func TestAFileThatNeverFinishesFailsTheCommand(t *testing.T) {
	cases := []struct {
		name     string
		kind     string
		finished bool
		exit     int
		code     int
		err      string
	}{
		{"finished", frameFileOpen, true, exitOK, exitOK, ""},
		{"cut off", frameFileOpen, false, exitOK, exitSoftware, "receptor: the file was cut off before it finished\n"},
		{"new file cut off", frameFileNew, false, exitOK, exitSoftware, "receptor: the file was cut off before it finished\n"},
		{"cut off by a refusal", frameFileOpen, false, exitDenied, exitDenied, ""},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			home := t.TempDir()
			t.Setenv("HOME", home)
			sock := fakeBroker(t, func(_ hello, _ *bufio.Reader, w net.Conn) {
				send(w, frame{T: c.kind, Path: filepath.Join(home, "photo.jpg")})
				send(w, frame{T: frameFileData, D: base64Encode([]byte("half"))})
				if c.finished {
					send(w, frame{T: frameFileClose})
				}
				send(w, frame{T: frameExit, C: code(c.exit)})
			})
			t.Setenv("RECEPTOR_SOCKET", sock)
			var out, stderr bytes.Buffer
			got := run([]string{"status"}, strings.NewReader(""), &out, &stderr)
			if got != c.code || !strings.HasPrefix(stderr.String(), c.err) || (c.err == "" && stderr.Len() != 0) {
				t.Fatalf("got %d %q", got, stderr.String())
			}
		})
	}
}

func TestAQuestionAboutAPathIsItsOwnReplyAndNeverStdin(t *testing.T) {
	asked, err := parseBrokerReply([]byte(`{"t":"pathkind","path":"/data/report.pdf"}`))
	if err != nil || asked.kind != replyPathKind || asked.path != "/data/report.pdf" {
		t.Fatalf("got %#v, %v", asked, err)
	}
	bare, err := parseBrokerReply([]byte(`{"t":"pathkind"}`))
	if err != nil || bare.kind != replyPathKind || bare.path != "" {
		t.Fatalf("got %#v, %v", bare, err)
	}
	if _, err := parseBrokerReply([]byte(`{"t":"pathkind","path":1}`)); err == nil {
		t.Fatal("a path that is not a string is refused")
	}
}

func TestAnAnswerAboutAPathIsNotSomethingTheBrokerSends(t *testing.T) {
	reply, err := parseBrokerReply([]byte(`{"t":"kind","d":"file"}`))
	if err != nil || reply.kind != replyIgnored {
		t.Fatalf("got %#v, %v", reply, err)
	}
}
