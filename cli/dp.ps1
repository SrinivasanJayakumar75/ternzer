#!/usr/bin/env pwsh
# dp — tiny CLI for the platform.
#   $env:DP_URL   default http://localhost:8090
#   $env:DP_TOKEN default dev-token
param(
    [Parameter(Mandatory, Position = 0)]
    [ValidateSet('projects', 'services', 'create', 'deploy', 'status', 'logs', 'domains', 'env', 'rollback')]
    [string]$Command,

    [Parameter(Position = 1)]
    [string]$Target,

    [string]$Name,
    [string]$Image,
    [string]$Repo,
    [string]$Branch = 'main',
    [int]$Port,
    [string]$Set,

    [switch]$Watch
)

$ErrorActionPreference = 'Stop'

$Base = if ($env:DP_URL) { $env:DP_URL.TrimEnd('/') } else { 'http://localhost:8090' }
$Token = if ($env:DP_TOKEN) { $env:DP_TOKEN } else { 'dev-token' }
$Headers = @{ Authorization = "Bearer $Token" }

function Call {
    param([string]$Method, [string]$Path, $Body)
    $req = @{ Method = $Method; Uri = "$Base/api/v1$Path"; Headers = $Headers }
    if ($null -ne $Body) {
        $req.Body = ($Body | ConvertTo-Json -Depth 8)
        $req.ContentType = 'application/json'
    }
    $result = Invoke-RestMethod @req
    # Windows PowerShell hands back JSON arrays as a single pipeline item;
    # emit elements individually so `| Select-Object` behaves as expected.
    if ($result -is [System.Array]) {
        foreach ($item in $result) { $item }
    } else {
        $result
    }
}

function Wait-Deployment {
    param([string]$Id)
    while ($true) {
        $d = Call GET "/deployments/$Id"
        Write-Host ("#{0} {1}" -f $d.seq, $d.status) -ForegroundColor Cyan
        if ($d.status -in @('ACTIVE', 'FAILED', 'CRASHED', 'STOPPED', 'SUPERSEDED')) { return $d }
        Start-Sleep -Seconds 2
    }
}

function Resolve-ServiceId {
    param([string]$Value)
    if (-not $Value) { throw 'a service id or name is required' }
    if ($Value -match '^[0-9a-fA-F]{8}-') { return $Value }
    $match = @(Call GET '/services') | Where-Object { $_.name -eq $Value } | Select-Object -First 1
    if (-not $match) { throw "service '$Value' not found" }
    return $match.id
}

switch ($Command) {
    'projects' {
        $items = @(Call GET '/projects')
        $items | ForEach-Object {
            [pscustomobject]@{
                slug  = $_.project.slug
                id    = $_.project.id
                envs  = ($_.environments | ForEach-Object { $_.name }) -join ', '
            }
        } | Format-Table -AutoSize
    }

    'services' {
        $path = if ($Target) { "/services?projectId=$Target" } else { '/services' }
        $items = @(Call GET $path)
        $items | Select-Object name, source, imageRef, repoUrl, port, id | Format-Table -AutoSize
    }

    'create' {
        if (-not $Target) { throw 'usage: dp.ps1 create <projectId|slug> -Name api -Image nginx:alpine [-Port 80]' }
        if (-not $Name) { throw '-Name is required' }
        if (-not $Image -and -not $Repo) { throw 'provide -Image or -Repo' }

        $project = @(Call GET '/projects') | Where-Object {
            $_.project.id -eq $Target -or $_.project.slug -eq $Target
        } | Select-Object -First 1
        if (-not $project) { throw "project '$Target' not found" }

        $body = @{ environmentId = $project.environments[0].id; name = $Name }
        if ($Image) { $body.source = 'IMAGE'; $body.imageRef = $Image }
        else { $body.source = 'GIT'; $body.repoUrl = $Repo; $body.branch = $Branch }
        if ($Port) { $body.port = $Port }

        $svc = Call POST '/services' $body
        [pscustomobject]@{
            id       = $svc.service.id
            name     = $svc.service.name
            domain   = $svc.domains[0].hostname
            domains  = ($svc.domains | ForEach-Object { $_.hostname }) -join ', '
        } | Format-List
    }

    'deploy' {
        if (-not $Target) { throw 'usage: dp.ps1 deploy <serviceId|name> [-Watch]' }
        $svcId = Resolve-ServiceId $Target
        $d = Call POST "/services/$svcId/deployments" @{ reason = 'cli deploy' }
        Write-Host "queued deployment $($d.id) (#$($d.seq))"
        if ($Watch) { Wait-Deployment $d.id | Format-List } else { $d | Format-List }
    }

    'status' {
        if (-not $Target) { throw 'usage: dp.ps1 status <deploymentId>' }
        Wait-Deployment $Target | Format-List
    }

    'logs' {
        if (-not $Target) { throw 'usage: dp.ps1 logs <deploymentId>' }
        Call GET "/deployments/$Target/logs"
    }

    'domains' {
        if (-not $Target) { throw 'usage: dp.ps1 domains <serviceId|name>' }
        $svcId = Resolve-ServiceId $Target
        $items = @(Call GET "/services/$svcId/domains")
        $items | Select-Object hostname, certState, custom | Format-Table -AutoSize
    }

    'rollback' {
        if (-not $Target) { throw 'usage: dp.ps1 rollback <deploymentId> [-Watch]' }
        $d = Call POST "/deployments/$Target/rollback"
        Write-Host "queued rollback deployment $($d.id) (#$($d.seq))"
        if ($Watch) { Wait-Deployment $d.id | Format-List } else { $d | Format-List }
    }

    'env' {
        if (-not $Target) { throw 'usage: dp.ps1 env <serviceId|name> [-Set KEY=VALUE]' }
        $svcId = Resolve-ServiceId $Target
        if ($Set) {
            $idx = $Set.IndexOf('=')
            if ($idx -lt 1) { throw '-Set must look like KEY=VALUE' }
            $key = $Set.Substring(0, $idx)
            $value = $Set.Substring($idx + 1)
            Call POST "/services/$svcId/env" @{ key = $key; value = $value } | Out-Null
            Write-Host "set $key"
        }
        Call GET "/services/$svcId/env"
    }
}

