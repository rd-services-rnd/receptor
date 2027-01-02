package main

import (
	"encoding/base64"
	"encoding/json"
	"net"
	"strings"
	"testing"
	"time"
)

func TestFramesKeepTheirJSONShape(t *testing.T) {
	texts := []struct{ text, field string }{
		{"", ""},
		{"sample", `,"d":"sample"`},
		{"line\nnext", `,"d":"line\nnext"`},
		{"\"\\", `,"d":"\"\\"`},
		{"日本語", `,"d":"日本語"`},
	}
	exits := []struct {
		code  *int
		field string
	}{
		{nil, ""},
		{code(0), `,"c":0`},
		{code(77), `,"c":77`},
	}
	for _, kind := range everyFrameKind {
		for _, text := range texts {
			for _, exit := range exits {
				got, err := json.Marshal(frame{T: kind, D: text.text, C: exit.code, Path: "output.bin"})
				if err != nil {
					t.Fatal(err)
				}
				want := `{"t":"` + kind + `"` + text.field + exit.field + `,"path":"output.bin"}`
				if string(got) != want {
					t.Errorf("got  %s\nwant %s", got, want)
				}
			}
		}
	}
}

func TestEachFrameKindKeepsOnlyItsOwnFields(t *testing.T) {
	for _, kind := range everyFrameKind {
		for _, text := range []string{"", "sample", "line\nnext", "\"\\", "日本語"} {
			for _, exit := range []*int{nil, code(0), code(77)} {
				line, err := json.Marshal(frame{T: kind, D: text, C: exit, Path: "output.bin"})
				if err != nil {
					t.Fatal(err)
				}
				got, err := parseBrokerReply(line)
				if err != nil {
					t.Fatal(err)
				}
				if want := buildExpectedReply(kind, text, exit); got != want {
					t.Errorf("%s\ngot  %+v\nwant %+v", line, got, want)
				}
			}
		}
	}
}

var everyFrameKind = []string{"", "out", "err", "exit", "stdin", "in", "eof", "fnew", "pathkind", "kind", "fopen", "fdata", "fclose", "photo-stage", "photo-commit", "photo-discard", "photo-ready", "photo-saved", "unknown"}

func buildExpectedReply(kind, text string, exit *int) brokerReply {
	switch kind {
	case "out":
		return brokerReply{kind: replyOutput, text: text}
	case "err":
		return brokerReply{kind: replyError, text: text}
	case "exit":
		if exit == nil {
			return brokerReply{kind: replyMissingExit}
		}
		return brokerReply{kind: replyExit, code: *exit}
	case "stdin":
		return brokerReply{kind: replyStdin}
	case "photo-stage":
		return brokerReply{kind: replyPhotoStage, path: "output.bin"}
	case "photo-commit":
		return brokerReply{kind: replyPhotoCommit}
	case "photo-discard":
		return brokerReply{kind: replyPhotoDiscard}
	case "fnew":
		return brokerReply{kind: replyFileNew, path: "output.bin"}
	case "pathkind":
		return brokerReply{kind: replyPathKind, path: "output.bin"}
	case "fopen":
		return brokerReply{kind: replyFileOpen, path: "output.bin"}
	case "fdata":
		return brokerReply{kind: replyFileData, encoded: encodedFileData(text)}
	case "fclose":
		return brokerReply{kind: replyFileClose}
	default:
		return brokerReply{kind: replyIgnored}
	}
}

func TestStdinWritesTheDataAndEndFrames(t *testing.T) {
	reader, writer := net.Pipe()
	defer reader.Close()
	defer writer.Close()
	if err := reader.SetDeadline(time.Now().Add(5 * time.Second)); err != nil {
		t.Fatal(err)
	}
	payload := "sample\n\x00bytes"
	go sendStdin(writer, strings.NewReader(payload))
	decoder := json.NewDecoder(reader)
	var data, end frame
	if err := decoder.Decode(&data); err != nil {
		t.Fatal(err)
	}
	if err := decoder.Decode(&end); err != nil {
		t.Fatal(err)
	}
	actual, err := base64.StdEncoding.DecodeString(data.D)
	if err != nil {
		t.Fatal(err)
	}
	if data.T != "in" || string(actual) != payload || end.T != "eof" || end.D != "" {
		t.Fatalf("stdin frames %#v %#v, payload %q", data, end, actual)
	}
}
