// Package httpclient — HTTP-клиент с User-Agent, ретраями и throttling по хостам.
package httpclient

import (
	"context"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strings"
	"sync"
	"time"
	"unicode/utf8"
)

// DefaultUserAgent — браузерный UA; многие зеркала отдают 403 на дефолтный Go UA.
const DefaultUserAgent = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 " +
	"(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

const maxAttempts = 3

// statusWAFChallenge — код ответа WAF DiamWall (JS-челлендж, например на z-library.sk).
// Ретраить бессмысленно: клиент не исполняет JavaScript, челлендж не пройдёт.
const statusWAFChallenge = 517

// bodySnippetLen — сколько байт тела ответа включать в ResponseError для диагностики.
const bodySnippetLen = 256

// ResponseError — ошибка HTTP-ответа с кодом состояния, не подлежащего повтору
// (4xx и WAF-челлендж 517). BodySnippet содержит начало тела ответа — по нему
// адаптеры распознают, например, JS-челлендж WAF («dwid»).
type ResponseError struct {
	URL         string
	StatusCode  int
	BodySnippet string
}

func (e *ResponseError) Error() string {
	return fmt.Sprintf("request %s: unexpected status %d", e.URL, e.StatusCode)
}

// IsBlockedByWAF проверяет, указывает ли ошибка на блокировку автоматических запросов
// WAF DiamWall (статус 517 или JS-челлендж с dwid в теле ответа). Клиент не исполняет
// JavaScript, поэтому такой челлендж не пройти — адаптеры показывают пользователю
// понятное сообщение вместо сырой ошибки.
func IsBlockedByWAF(err error) bool {
	var re *ResponseError
	if !errors.As(err, &re) {
		return false
	}
	return re.StatusCode == statusWAFChallenge || strings.Contains(re.BodySnippet, "dwid")
}

// Client обёртка над http.Client с повторами и ограничением частоты запросов к одному хосту.
type Client struct {
	http        *http.Client
	userAgent   string
	minInterval time.Duration

	mu   sync.Mutex
	last map[string]time.Time
}

// New создаёт клиент. minInterval — минимальный интервал между запросами к одному хосту
// (в тестах передавайте малое значение).
func New(userAgent string, timeout, minInterval time.Duration) *Client {
	if userAgent == "" {
		userAgent = DefaultUserAgent
	}
	return &Client{
		http:        &http.Client{Timeout: timeout},
		userAgent:   userAgent,
		minInterval: minInterval,
		last:        map[string]time.Time{},
	}
}

// GetBody выполняет GET с ретраями на 5xx (кроме WAF-челленджа 517)/429 и сетевые ошибки,
// возвращает тело ответа. На неретраибельные статусы (4xx, 517) возвращает *ResponseError.
func (c *Client) GetBody(ctx context.Context, rawURL string) ([]byte, error) {
	var lastErr error
	for attempt := 1; attempt <= maxAttempts; attempt++ {
		c.throttle(rawURL)

		req, err := http.NewRequestWithContext(ctx, http.MethodGet, rawURL, nil)
		if err != nil {
			return nil, fmt.Errorf("build request %s: %w", rawURL, err)
		}
		req.Header.Set("User-Agent", c.userAgent)
		req.Header.Set("Accept", "text/html,application/xhtml+xml")

		resp, err := c.http.Do(req)
		if err != nil {
			lastErr = err
			c.sleepBackoff(attempt)
			continue
		}

		body, readErr := io.ReadAll(resp.Body)
		resp.Body.Close()
		if readErr != nil {
			lastErr = readErr
			c.sleepBackoff(attempt)
			continue
		}

		switch {
		case resp.StatusCode >= 200 && resp.StatusCode < 300:
			return body, nil
		case resp.StatusCode == statusWAFChallenge:
			// WAF DiamWall: JS-челлендж, повтор не поможет — отдаём ошибку с телом.
			return nil, &ResponseError{URL: rawURL, StatusCode: resp.StatusCode, BodySnippet: snippet(body)}
		case resp.StatusCode == http.StatusTooManyRequests || resp.StatusCode >= 500:
			lastErr = fmt.Errorf("status %d", resp.StatusCode)
			c.sleepBackoff(attempt)
		default:
			// 4xx (кроме 429) — ретраить бессмысленно.
			return nil, &ResponseError{URL: rawURL, StatusCode: resp.StatusCode, BodySnippet: snippet(body)}
		}
	}
	return nil, fmt.Errorf("request %s failed after %d attempts: %w", rawURL, maxAttempts, lastErr)
}

// snippet возвращает начало тела ответа (до bodySnippetLen байт, с обрезкой по границам UTF-8).
func snippet(body []byte) string {
	if len(body) <= bodySnippetLen {
		return string(body)
	}
	s := string(body[:bodySnippetLen])
	// отрезаем неполную rune в хвосте, чтобы не получать невалидный UTF-8
	for len(s) > 0 {
		r, size := utf8.DecodeLastRuneInString(s)
		if r != utf8.RuneError || size > 1 {
			break
		}
		s = s[:len(s)-1]
	}
	return s
}

func (c *Client) throttle(rawURL string) {
	host := hostOf(rawURL)
	if host == "" || c.minInterval <= 0 {
		return
	}
	c.mu.Lock()
	last, ok := c.last[host]
	c.last[host] = time.Now()
	c.mu.Unlock()

	if !ok {
		return
	}
	if wait := c.minInterval - time.Since(last); wait > 0 {
		time.Sleep(wait)
	}
}

func (c *Client) sleepBackoff(attempt int) {
	wait := time.Duration(attempt*attempt) * 100 * time.Millisecond
	time.Sleep(wait)
}

func hostOf(rawURL string) string {
	if u, err := url.Parse(rawURL); err == nil {
		return u.Host
	}
	// Фолбэк для не-URL-строк.
	if idx := strings.Index(rawURL, "://"); idx >= 0 {
		rest := rawURL[idx+3:]
		if slash := strings.IndexByte(rest, '/'); slash >= 0 {
			rest = rest[:slash]
		}
		return rest
	}
	return ""
}
