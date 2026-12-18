<?php
/**
 * AnuarJohari_TestLAB PHP runner (dalaman). Dipanggil oleh portal sahaja.
 * POST JSON: {"path": "folder/fail.php", "mode": "run|lint|composer", "args": [], "timeout": 60}
 * Balasan: NDJSON  {"t":"out"|"err"|"end", ...}
 */
set_time_limit(0);
ignore_user_abort(false);
header('Content-Type: application/x-ndjson');
header('X-Accel-Buffering: no');
while (ob_get_level() > 0) { ob_end_flush(); }

function emit(array $o): void { echo json_encode($o, JSON_UNESCAPED_UNICODE | JSON_INVALID_UTF8_SUBSTITUTE), "\n"; flush(); }

$token = getenv('RUNNER_TOKEN') ?: '';
$given = $_SERVER['HTTP_X_RUNNER_TOKEN'] ?? '';
if ($token === '' || !hash_equals($token, $given)) { http_response_code(403); emit(['t' => 'end', 'code' => -1, 'error' => 'forbidden']); exit; }

$req = json_decode(file_get_contents('php://input'), true) ?: [];
if (($req['mode'] ?? '') === 'version') {
    emit(['t' => 'out', 'd' => PHP_VERSION . "\n" . implode(', ', get_loaded_extensions())]);
    emit(['t' => 'end', 'code' => 0, 'ms' => 0]); exit;
}
$root = realpath('/var/www/html');
$file = realpath($root . '/' . ltrim((string)($req['path'] ?? ''), '/'));
if ($file === false || strpos($file, $root . '/') !== 0 && $file !== $root) {
    emit(['t' => 'err', 'd' => "Fail tidak dijumpai: " . ($req['path'] ?? '') . "\n"]);
    emit(['t' => 'end', 'code' => 127, 'ms' => 0]); exit;
}
$mode = $req['mode'] ?? 'run';
$timeout = max(1, min(600, (int)($req['timeout'] ?? 60)));
$args = array_map('strval', (array)($req['args'] ?? []));
$cwd = is_dir($file) ? $file : dirname($file);

switch ($mode) {
    case 'lint':     $cmd = array_merge(['php', '-l', $file]); break;
    case 'composer': $cmd = ['composer', 'install', '--no-interaction', '--no-progress', '--working-dir=' . $cwd]; break;
    case 'phpunit':
        $bin = $cwd . '/vendor/bin/phpunit';
        $cmd = is_file($bin) ? ['php', $bin, $file] : ['php', '-r', 'fwrite(STDERR, "PHPUnit tiada. Tambah phpunit dalam composer.json & jalankan composer install.\n"); exit(1);'];
        break;
    default:         $cmd = array_merge(['php', '-d', 'display_errors=stderr', $file], $args);
}

$env = getenv();
unset($env['RUNNER_TOKEN'], $env['PORTAL_PASSWORD'], $env['PORTAL_USER']);
$env['HOME'] = '/tmp';
$env['COMPOSER_HOME'] = '/tmp/composer';
$start = microtime(true);
$proc = proc_open($cmd, [0 => ['pipe', 'r'], 1 => ['pipe', 'w'], 2 => ['pipe', 'w']], $pipes, $cwd, $env);
if (!is_resource($proc)) { emit(['t' => 'err', 'd' => "Gagal memulakan PHP\n"]); emit(['t' => 'end', 'code' => -1, 'ms' => 0]); exit; }
fclose($pipes[0]);
stream_set_blocking($pipes[1], false);
stream_set_blocking($pipes[2], false);
$timedOut = false;
$open = [1 => $pipes[1], 2 => $pipes[2]];
while ($open) {
    $r = array_values($open); $w = null; $e = null;
    $n = @stream_select($r, $w, $e, 0, 200000);
    foreach ($r as $p) {
        $chunk = fread($p, 8192);
        $k = array_search($p, $open, true);
        if ($chunk === '' || $chunk === false) { if (feof($p)) { fclose($p); unset($open[$k]); } continue; }
        emit(['t' => $k === 1 ? 'out' : 'err', 'd' => $chunk]);
    }
    if (connection_aborted()) { proc_terminate($proc, 9); break; }
    if (microtime(true) - $start > $timeout) {
        $timedOut = true;
        proc_terminate($proc, 9);
        foreach ($open as $p) { fclose($p); }
        break;
    }
}
$status = proc_get_status($proc);
$code = proc_close($proc);
if ($code === -1 && isset($status['exitcode']) && $status['exitcode'] !== -1) { $code = $status['exitcode']; }
$ms = (int)round((microtime(true) - $start) * 1000);
if ($timedOut) { emit(['t' => 'err', 'd' => "\n[TAMAT MASA] Skrip dihentikan selepas {$timeout}s\n"]); $code = 124; }
emit(['t' => 'end', 'code' => $code, 'ms' => $ms]);
