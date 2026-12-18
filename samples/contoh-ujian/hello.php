<?php
declare(strict_types=1);

function salam(string $nama): string
{
    return "Selamat datang, {$nama}!";
}

$nama = $argv[1] ?? ($_GET['nama'] ?? 'Penguji');
echo salam($nama), PHP_EOL;
echo 'Versi PHP: ', PHP_VERSION, PHP_EOL;
echo 'Masa server: ', date('Y-m-d H:i:s'), PHP_EOL;
