<#--
  Layout do login do Fiscal Audit. Baseado no template.ftl do tema "base" do
  Keycloak 26.8.2: mantém os mesmos blocos (header, form, info, socialProviders),
  scripts de sessão e mensagens, e muda só a apresentação.
-->
<#import "footer.ftl" as loginFooter>
<#macro registrationLayout bodyClass="" displayInfo=false displayMessage=true displayRequiredFields=false>
<!DOCTYPE html>
<html class="${properties.kcHtmlClass!}" lang="${lang}">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <meta name="robots" content="noindex, nofollow">
    <title>${msg("faPageTitle")}</title>
    <link rel="icon" type="image/svg+xml" href="${url.resourcesPath}/img/favicon.svg" />
    <#if properties.styles?has_content>
        <#list properties.styles?split(' ') as style>
            <link href="${url.resourcesPath}/${style}" rel="stylesheet" />
        </#list>
    </#if>
    <#if properties.scripts?has_content>
        <#list properties.scripts?split(' ') as script>
            <script src="${url.resourcesPath}/${script}" type="text/javascript"></script>
        </#list>
    </#if>
    <script type="importmap">
        {
            "imports": {
                "rfc4648": "${url.resourcesCommonPath}/vendor/rfc4648/rfc4648.js"
            }
        }
    </script>
    <#if scripts??>
        <#list scripts as script>
            <script src="${script}" type="text/javascript"></script>
        </#list>
    </#if>
    <script type="module">
        <#outputformat "JavaScript">
        import { startSessionPolling } from ${(url.resourcesPath + "/js/authChecker.js")?c};

        startSessionPolling(
            ${url.ssoLoginInOtherTabsUrl?c}
        );
        </#outputformat>
    </script>
    <#if authenticationSession??>
        <script type="module">
            <#outputformat "JavaScript">
            import { checkAuthSession } from ${(url.resourcesPath + "/js/authChecker.js")?c};

            checkAuthSession(
                ${authenticationSession.authSessionIdHash?c}
            );
            </#outputformat>
        </script>
    </#if>
</head>

<body class="${properties.kcBodyClass!} ${bodyClass}" data-page-id="login-${pageId}">
<div class="${properties.kcLoginClass!}">
    <aside class="fa-brand" aria-hidden="true">
        <div class="fa-brand-mark">
            <svg viewBox="0 0 32 32" width="36" height="36" focusable="false">
                <rect width="32" height="32" rx="6" fill="#1F5F6B"/>
                <path d="M8 10h16M8 16h10M8 22h6" stroke="#fff" stroke-width="2.4" stroke-linecap="round"/>
                <path d="M20 21.5l2.2 2.2L26 19.6" stroke="#8FD1A8" stroke-width="2.4" fill="none" stroke-linecap="round" stroke-linejoin="round"/>
            </svg>
            <span>Fiscal Audit</span>
        </div>
        <div class="fa-brand-copy">
            <p class="fa-brand-title">${msg("faBrandTitle")}</p>
            <p class="fa-brand-text">${msg("faBrandText")}</p>
        </div>
        <ul class="fa-brand-points">
            <li>${msg("faBrandPoint1")}</li>
            <li>${msg("faBrandPoint2")}</li>
            <li>${msg("faBrandPoint3")}</li>
        </ul>
    </aside>

    <main class="fa-panel">
        <div class="${properties.kcFormCardClass!}">
            <div class="fa-card-mark">
                <svg viewBox="0 0 32 32" width="28" height="28" focusable="false" aria-hidden="true">
                    <rect width="32" height="32" rx="6" fill="#1F5F6B"/>
                    <path d="M8 10h16M8 16h10M8 22h6" stroke="#fff" stroke-width="2.4" stroke-linecap="round"/>
                    <path d="M20 21.5l2.2 2.2L26 19.6" stroke="#8FD1A8" stroke-width="2.4" fill="none" stroke-linecap="round" stroke-linejoin="round"/>
                </svg>
                <span>Fiscal Audit</span>
            </div>

            <header class="${properties.kcFormHeaderClass!}">
            <#if !(auth?has_content && auth.showUsername() && !auth.showResetCredentials())>
                <h1 id="kc-page-title"><#nested "header"></h1>
            <#else>
                <#nested "show-username">
                <h1 id="kc-page-title"><#nested "header"></h1>
                <div id="kc-username" class="fa-attempted">
                    <span id="kc-attempted-username">${auth.attemptedUsername}</span>
                    <a id="reset-login" href="${url.loginRestartFlowUrl}">${msg("faRestartLogin")}</a>
                </div>
            </#if>
            <#if displayRequiredFields>
                <p class="fa-required-note"><span class="required">*</span> ${msg("requiredFields")}</p>
            </#if>
            </header>

            <div id="kc-content">
                <div id="kc-content-wrapper">
                <#if displayMessage && message?has_content && (message.type != 'warning' || !isAppInitiatedAction??)>
                    <div class="${properties.kcAlertClass!} fa-alert-${message.type}" role="<#if message.type = 'error'>alert<#else>status</#if>">
                        <span class="${properties.kcAlertTitleClass!}">${kcSanitize(message.summary)?no_esc}</span>
                    </div>
                </#if>

                <#nested "form">

                <#if auth?has_content && auth.showTryAnotherWayLink()>
                    <form id="kc-select-try-another-way-form" action="${url.loginAction}" method="post">
                        <div class="${properties.kcFormGroupClass!}">
                            <input type="hidden" name="tryAnotherWay" value="on"/>
                            <a href="#" id="try-another-way"
                               onclick="document.forms['kc-select-try-another-way-form'].requestSubmit();return false;">${msg("doTryAnotherWay")}</a>
                        </div>
                    </form>
                </#if>

                <#nested "socialProviders">

                <#if displayInfo>
                    <div id="kc-info" class="${properties.kcSignUpClass!}">
                        <#nested "info">
                    </div>
                </#if>
                </div>
            </div>

            <@loginFooter.content/>
        </div>
        <p class="fa-legal">${msg("faFooter")}</p>
    </main>
</div>
</body>
</html>
</#macro>
