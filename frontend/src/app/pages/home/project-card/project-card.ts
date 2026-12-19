import { Component, computed, input } from '@angular/core';
import { MatCardModule } from '@angular/material/card';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { TranslatePipe } from '../../../common/pipes/translate-pipe';

@Component({
  selector: 'app-project-card',
  imports: [MatCardModule, MatButtonModule, MatIconModule, TranslatePipe],
  templateUrl: './project-card.html',
  styleUrl: './project-card.scss',
})
export class ProjectCardComponent {
  readonly title = input.required<string>();
  readonly description = input.required<string>();
  readonly category = input<string>('Comunitate');
  readonly location = input<string>('Chișinău, Moldova');
  readonly imageUrl = input<File | string>('https://lh3.googleusercontent.com/rd-gg/AATV_T4e5IOR9gIP_GKdzKsQ3hHSSyq6y1YaXotWOP2usnXW_4Uxg6xMsFTdcHApKqfsYYjxzoMWbGxD-gxguANVcyPBOiy-Mnw97wgwSj_21L45gyv8KALm7qIlwO10Q7YVTzObOGe8XRqZM5yuoIuYLnxvhLPdrSqWb2Q9mOyXny_4_otk1N2qWE0v7fmMXqil0zthbjOWHKADD0v3p3uD8GSerylDlIiTPf5_oY5XZI_Lwm8iH-qOkWV9jVxBXV6_tt3zQlbCE7SEYrG5_bVi0mlOOyc7cmdedZ3LQJ_pCiyWKLPcaZwrnaDuOIHYPlOgfGoSoNhEoCll8FE7mxdP4lnPPnyG7mdlfxWRvceCA6EBjbwAF_JGPJepEO0Msw3NhE2SIzhmByx7xUm_w-EIggLx7PKv8w9QSLNU8L4puXUVXADEOxK7rSXOl-mX57sHLCB1Rcqa7mMUF5g03jrBpyPk_6xS13BRMmtx-qMLOwiZqraPlviQkbWMCikpHMHuFETp9XOzJ2R9vw54Yr0KIFQR48Csui4B8axeLhVSYrTlkeLkKNyi1adCBat14G1QawuJcwOn4UGuOMUUqzsF0DZsbyP8u7mVx1y5VMHRe4TdiwqWFgbD08uH_v-wpR39MNDewGTpKN_kH3Ox4d5dq9V04AWAEgt7_tVRhSLMjnFdh2W4OOscgDxFl13sWuqqvFEZ-cmutVM1oDhVmi5dM5_VPKFO3frQclUZCAIo7TejgfWnA-RL1raDBKHzKclDBD4RjzSB61BWcrKxc6nZrP2EIeFgGSIt5e48hJHlMB4UiIcDUeqLQqbX5k9C9zzkZGxkWEd3yMpb2q0QgIObFmyNL3TT2W_fwIqn11UHqJDTkl0uiN7GtlrWy02qFjQG7XDPy8b050ZO1JqfTegX_07cS7w8mMN1y8V2KzvZpjXf_c8R7uoOekx-a_6tAlNFu9xqf6bfH2l6y4NRzQ_xXD4sgJySsAm-BkZ7WrzBwhWYi9bjPwNuBdDtaE_25EUPm44npeLILWLKWWLSIIQ0LMrjo_8drUCF5jdQM827E-YkNFylqpIOI4YIw31ZYmlpgLWYaPeVMU08iK2HFXc_I4-e9-mvt_ClRSKaqTRzzQJAG5T6-dR8ix0MnnqO2ghgXnALT-8REP5KL-AQcURXL63dOgvco5t7nky2FsjsqoO9angnUtj48oPOBZTT-4JtLgMEAq-RIzcfqvOp-L9Z74naW5bB3v9yd4Oh-DtkN2G_UXrkBNfxU64T6xoyXDDhO1sBYAqzE_xMd4gi7EDZpvi1ThlX5cihRt1k4lUBZN8weRFLMzRIIwYpHK_2dcrAQ3HO1WOjJxeHGDfR3LKAabH5DROTHBioc0LiZC_OH6sUyWZleY0rYYIb3Hzg8A8_Ns_7EpAJorVscT94hGr0KdQb8CAiSIniIrAGPNrysEWyhI7OE5MbmBU3_0OqdwZn4U0AwXSvOuXfRrePiuXQutnM1nT_BykQPa5v78M-DzIS9YUDuNPsWFz89mYAL5Y3XcJ6cCbLz-qCGo9zQ2EgV6evFd1jj_fWFQKbJ3kjSw=s1152-rw');

  readonly displayUrl = computed<string>(() => {
    const img = this.imageUrl();
    if (!img) {
      return '';
    }
    if (typeof img === 'string') {
      return img;
    }
    if (typeof window !== 'undefined' && typeof URL !== 'undefined' && URL.createObjectURL) {
      return URL.createObjectURL(img);
    }
    return '';
  });
}
