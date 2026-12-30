package httpclient

import (
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync/atomic"
	"testing"
	"time"
	"unicode/utf8"
)

func TestGetBodyRetriesOn500(t *testing.T) {
	var attempts int32
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		n := atomic.AddInt32(&attempts, 1)
		if n < 3 {
			w.WriteHeader(http.StatusInternalServerError)
			return
		}
		_, _ = w.Write([]byte("ok"))
	}))
	defer srv.Close()

	c := New("", time.Second, 0) // без throttling
	body, err := c.GetBody(context.Background(), srv.URL)
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if string(body) != "ok" {
		t.Errorf("body = %q, want ok", body)
	}
	if attempts != 3 {
		t.Errorf("attempts = %d, want 3", attempts)
	}
}

func TestGetBodySendsUserAgent(t *testing.T) {
	var gotUA string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		gotUA = r.Header.Get("User-Agent")
		_, _ = w.Write([]byte("ok"))
	}))
	defer srv.Close()

	c := New("", time.Second, 0)
	if _, err := c.GetBody(context.Background(), srv.URL); err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if !strings.Contains(gotUA, "Mozilla") {
		t.Errorf("User-Agent = %q, want browser-like UA", gotUA)
	}
}

func TestGetBody4xxNoRetry(t *testing.T) {
	var attempts int32
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		atomic.AddInt32(&attempts, 1)
		w.WriteHeader(http.StatusNotFound)
	}))
	defer srv.Close()

	c := New("", time.Second, 0)
	_, err := c.GetBody(context.Background(), srv.URL)
	if err == nil {
		t.Fatal("expected error for 404")
	}
	if attempts != 1 {
		t.Errorf("attempts = %d, want 1 (no retry on 4xx)", attempts)
	}
	if !strings.Contains(err.Error(), "404") {
		t.Errorf("error = %q, want it to mention status 404", err.Error())
	}
	var re *ResponseError
	if !errors.As(err, &re) {
		t.Fatalf("error type = %T, want *ResponseError", err)
	}
	if re.StatusCode != http.StatusNotFound {
		t.Errorf("StatusCode = %d, want 404", re.StatusCode)
	}
}

func TestGetBody517NoRetryWithSnippet(t *testing.T) {
	var attempts int32
	challenge := []byte(`<html><script>var dwid = "abc123"; /* DiamWall challenge */</script></html>`)
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		atomic.AddInt32(&attempts, 1)
		w.WriteHeader(517)
		_, _ = w.Write(challenge)
	}))
	defer srv.Close()

	c := New("", time.Second, 0)
	_, err := c.GetBody(context.Background(), srv.URL)
	if err == nil {
		t.Fatal("expected error for 517 WAF challenge")
	}
	if attempts != 1 {
		t.Errorf("attempts = %d, want 1 (no retry on WAF challenge)", attempts)
	}
	var re *ResponseError
	if !errors.As(err, &re) {
		t.Fatalf("error type = %T, want *ResponseError", err)
	}
	if re.StatusCode != 517 {
		t.Errorf("StatusCode = %d, want 517", re.StatusCode)
	}
	if !strings.Contains(re.BodySnippet, "dwid") {
		t.Errorf("BodySnippet = %q, want it to contain challenge marker", re.BodySnippet)
	}
}

func TestSnippetTrimsInvalidUTF8(t *testing.T) {
	// 255 байт 'x' + начало двухбайтовой rune «я» (D1 FF): срез в 256 байт рвёт её.
	body := append([]byte(strings.Repeat("x", 255)), 0xD1, 0xFF, 0xD0, 0xB1)
	got := snippet(body)
	if !utf8.ValidString(got) {
		t.Errorf("snippet = %q, want valid UTF-8", got)
	}
	if want := strings.Repeat("x", 255); got != want {
		t.Errorf("snippet length = %d, want %d (%q)", len(got), len(want), got)
	}
}

func TestThrottleSpacesRequestsPerHost(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		_, _ = w.Write([]byte("ok"))
	}))
	defer srv.Close()

	c := New("", time.Second, 150*time.Millisecond)
	start := time.Now()
	for i := 0; i < 2; i++ {
		if _, err := c.GetBody(context.Background(), srv.URL); err != nil {
			t.Fatalf("unexpected error: %v", err)
		}
	}
	elapsed := time.Since(start)
	if elapsed < 100*time.Millisecond {
		t.Errorf("elapsed = %v, expected throttling (>= 100ms)", elapsed)
	}
}

func TestHostOf(t *testing.T) {
	tests := []struct{ in, want string }{
		{"https://example.com/path", "example.com"},
		{"http://localhost:8080/x", "localhost:8080"},
		{"not a url", ""},
	}
	for _, tt := range tests {
		if got := hostOf(tt.in); got != tt.want {
			t.Errorf("hostOf(%q) = %q, want %q", tt.in, got, tt.want)
		}
	}
}
